"""Read-only supply diagnosis. The model ranks supported hypotheses/actions; all displayed text is code-owned."""
import copy
from decimal import Decimal, InvalidOperation
import json
from analysis import SYSTEM
from gateway import ToolError

PROMPT_VERSION='supply-v0.4.4'
ACTIONS={
 'QC_REVIEW':'由授权QC核对质量结论与冻结依据，在源批次页面人工决定是否解冻。',
 'PLAN_REPLACEMENT':'计划员或班组长核对未发占用，评估释放未发量和更换合格批次；取消预留不会退回已发材料。',
 'TRACE_ISSUED':'QC与班组核对已发料去向及受影响工单，按实际业务处置；本助手不自动召回或冲回实物。',
 'CHECK_QUALITY':'待检或不合格材料不参与可分配，请由QC完成真实检验并核对结论。',
 'CHECK_EXPIRY':'核对批次有效日期与替代材料，过期批次不可发料，不通过修改日期绕过校验。',
 'SOURCE_RECHECK':'到源批次页面核对最新状态与可用数量；扩展供料不改变课程已领数或原开工条件。',
 'CHECK_SYNC':'按原事件与来源版本核对发布、消费及投影，禁止通过再次收货、检验或发料补同步。',
 'ADMIN_MESSAGE_REVIEW':'联系管理员或全厂主管确认消息失败根因，再在消息诊断页人工决定原消息重放或归档。',
 'CHECK_EVIDENCE':'补齐缺失的源数据或完整影响记录后再判断；未知值和截断样本不能当作零或全量。',
 'REVIEW_REALLOCATION':'核对已保存的换批方案，由计划员或班组长在源页面人工确认；试算未占用目标库存，变化或过期需重新试算，已发料来源不变。',
}
HYPOTHESES={
 'QUALITY_HOLD':'批次质量风险仍可能需要复核；冻结原因记录本身不能证明根因，需QC核对原始检验依据。',
 'DOWNSTREAM_IMPACT':'已发料可能影响下游工单；是否需要召回或返工尚需QC与班组确认。',
 'SYNC_LAG':'异常页面与供料源状态可能因异步传递尚未收敛；需按事件与版本确认当前进展。',
 'DELIVERY_FAILURE':'已停止重试的相关消息可能影响投影更新；需管理员核对失败原因，不能直接认定库存操作失败。',
}
TOOLS={
 'get_supply_evidence':('读取固定批次的源状态、十进制库存余额和检验结论',['E1','E2']),
 'get_supply_impact':('读取当前批次的预留与已发料影响，汇总与截断样本分开展示',['E3']),
 'get_supply_messages':('读取此批次已授权事件及投影证据，不含原文或其他仓库消息',['E4']),
 'search_supply_procedures':('读取按有效版本检索的项目供料演示规程',[]),
}

def quantity(value):
 if isinstance(value,bool) or value is None:raise ToolError('缺少有效十进制数量')
 try:
  number=Decimal(str(value))
  if not number.is_finite() or number<0:raise InvalidOperation()
  return number
 except (InvalidOperation,ValueError):raise ToolError('缺少有效十进制数量')

def display(value):return format(quantity(value),'f').rstrip('0').rstrip('.') if '.' in format(quantity(value),'f') else format(quantity(value),'f')

class SnapshotTools:
 def __init__(self,snapshot):
  self.snapshot=snapshot;self.evidence={r['id']:r for r in snapshot['evidence']};self.calls=[];self.specs=dict(TOOLS)
  if 'E5' in self.evidence:self.specs['get_reallocation_proposal']=('读取已授权且固定的换批方案、目标批次、数量、有效状态；不能执行',['E5'])
 def invoke(self,name,args):
  if name not in self.specs or args!={}:raise ToolError('供料工具仅允许固定对象与空参数')
  self.calls.append(name)
  return self.snapshot['procedures'] if name=='search_supply_procedures' else [self.evidence[k] for k in self.specs[name][1] if k in self.evidence]

def rules(snapshot):
 evidence={r['id']:r for r in snapshot['evidence']}
 def data(k):return evidence.get(k,{}).get('data') if evidence.get(k,{}).get('status')=='ok' else None
 lot=data('E1') or {};stock=data('E2') or {};impact=data('E3') or {};messages=data('E4') or {}
 result=dict(promptVersion=PROMPT_VERSION,mode='rules',modelStatus='未配置模型，使用固定证据规则诊断，不是LLM回答',facts=[],hypotheses=[],actions=[],unknowns=[],trace=[],
  limitations=['供料源数据是单库只读快照，消息/投影读取时点不同，不构成跨服务一致快照。','数量只属于该扩展批次及原单位，不合计不同材料，不更新课程库存。','原因假设待业务核对；模型选择有效编号不等于根因准确。','没有执行解冻、发料、释放、重放或任何生产写操作。'])
 def add(group,code,text,refs):result[group].append(dict(code=code,text=text,evidence=refs))
 codes=[];hypotheses={}
 if lot:
  add('facts','LOT_STATE',f"源批次 {lot.get('supplierLot','未知')}：{'冻结中' if lot.get('frozen') else '未冻结'}；材料 {lot.get('materialCode')}，仓库 {lot.get('warehouseCode')}，源批次版本 {lot.get('version')}。",['E1'])
  if lot.get('frozen'):
   codes.append('QC_REVIEW');hypotheses['QUALITY_HOLD']=['E1','E2']
   add('unknowns','ROOT_CAUSE_UNKNOWN','冻结依据和质量根因仍需人工核对；本次快照不包含外部供应商报告或完整原始检验资料。',['E1'])
  if lot.get('expired'):add('facts','EXPIRED','源快照显示此批次已过有效日期，禁止发料。',['E1']);codes.append('CHECK_EXPIRY')
  balances=stock.get('balances')
  if isinstance(balances,list):
   available=Decimal(0);reserved=Decimal(0)
   try:
    for b in balances:
     on,res=quantity(b.get('onHandQty')),quantity(b.get('reservedQty'))
     if res>on:raise ToolError('库存余额异常')
     reserved+=res
     if b.get('qualityState')=='PASSED':available+=on-res
     if b.get('qualityState') in ('WAITING','FAILED') and on>0:codes.append('CHECK_QUALITY')
    if lot.get('frozen') or lot.get('expired'):available=Decimal(0)
    add('facts','STOCK_STATE',f"扩展批次可新增分配 {display(available)} {lot.get('unit','')}，仍占用 {display(reserved)} {lot.get('unit','')}；冻结、过期及待检/不合格数量不参与可分配。",['E1','E2'])
   except ToolError:add('unknowns','INVALID_QUANTITY','库存数量不完整或无效，不能确认可分配量。',['E2']);codes.append('CHECK_EVIDENCE')
  totals=(impact.get('impact') or {}).get('totals') or {}
  if totals:
   try:
    outstanding,issued=quantity(totals.get('outstandingQty')),quantity(totals.get('issuedQty'))
    add('facts','IMPACT_TOTAL',f"此批次关联 {totals.get('workOrderCount','未知')} 张工单；未发占用 {display(outstanding)} {lot.get('unit','')}，累计已发 {display(issued)} {lot.get('unit','')}。",['E3'])
    if outstanding>0 and (lot.get('frozen') or lot.get('expired')):codes.append('PLAN_REPLACEMENT')
    if issued>0 and lot.get('frozen'):codes.append('TRACE_ISSUED');hypotheses['DOWNSTREAM_IMPACT']=['E1','E3']
   except ToolError:add('unknowns','INVALID_IMPACT','影响数量不完整，不能确认受影响数量。',['E3']);codes.append('CHECK_EVIDENCE')
  sample=impact.get('impact') or {}
  if sample.get('truncated') or (impact.get('issues',{}).get('totals',{}).get('lineCount',0)>impact.get('issues',{}).get('limit',20)):
   add('unknowns','TRUNCATED','影响清单超过本次样本上限；上方汇总来自源查询，样本不能代替完整追溯明细。',['E3']);codes.append('CHECK_EVIDENCE')
  alert=messages.get('sourceAlert');projection=messages.get('projection')
  if alert:
   if not projection or projection.get('sourceVersion')!=alert.get('version') or projection.get('sourceStatus')!=alert.get('status'):
    add('facts','PROJECTION_BEHIND','本次读取的异常投影与供料源异常版本/状态未一致，以源批次为准。',['E1','E4']);codes.append('CHECK_SYNC');hypotheses['SYNC_LAG']=['E1','E4']
   else:add('facts','PROJECTION_MATCHED','本次读取时投影的源版本与状态已匹配；这不代表所有历史消息均已消费。',['E4'])
  events=messages.get('events') or [];failures=messages.get('failures') or []
  if any(e.get('publishState')=='DEAD' for e in events) or any(f.get('status')=='DEAD' for f in failures):
   add('facts','MESSAGE_DEAD','此批次相关消息存在已停止自动重试的记录；不能据此认定源库存事务失败。',['E4']);codes+=['CHECK_SYNC','ADMIN_MESSAGE_REVIEW'];hypotheses['DELIVERY_FAILURE']=['E4']
  elif any(e.get('publishState') in ('PENDING','IN_FLIGHT') for e in events) or any(f.get('status') in ('RETRY','PROCESSING') for f in failures):
   add('facts','MESSAGE_PENDING','此批次部分消息仍在发送或重试，本次读取尚未确认全部处理。',['E4']);codes.append('CHECK_SYNC')
  if messages.get('eventTotal',0)>len(events):add('unknowns','MESSAGE_TRUNCATED','消息证据只含最近20个关联事件，不能作为全量消息审计。',['E4'])
  codes.append('SOURCE_RECHECK')
 replacements=impact.get('replacements') or []
 if replacements:add('facts','REPLACEMENT_HISTORY',f"源追溯保存了 {len(replacements)} 条最近换批记录；原批次质量状态与新预留供料状态分别核对，已发料不因换批退回。",['E3'])
 proposal=data('E5')
 if proposal:
  status=proposal.get('effectiveStatus',proposal.get('status'))
  add('facts','REALLOCATION_PLAN',f"固定换批方案 {proposal.get('id','')}，当前状态 {status}；承接未发数量 {display(proposal['quantity'])} {lot.get('unit','')}，目标分配 {len(proposal.get('lines') or [])} 个批次；试算不预占库存。",['E5'])
  if status=='READY':codes.append('REVIEW_REALLOCATION')
  else:add('unknowns','PLAN_NOT_EXECUTABLE','方案已失效、已执行、已放弃或未满足完整库存条件，不能按此草案再次执行；请核对原结果或重新试算。',['E5'])
 else:codes.append('CHECK_EVIDENCE')
 for key,row in evidence.items():
  if row.get('status')!='ok':add('unknowns','EVIDENCE_UNAVAILABLE',f"{row.get('tool',key)}读取失败，此部分结论待确认。",[key]);codes.append('CHECK_EVIDENCE')
 for code in dict.fromkeys(codes):
  refs=['E5'] if code=='REVIEW_REALLOCATION' else ['E3'] if code in ('PLAN_REPLACEMENT','TRACE_ISSUED') else ['E4'] if code in ('CHECK_SYNC','ADMIN_MESSAGE_REVIEW') else ['E1']
  add('actions',code,ACTIONS[code],refs)
 result['allowedActionCodes']=[r['code'] for r in result['actions']];result['allowedHypotheses']=hypotheses;result['draft']=draft(result)
 return result

def draft(result):
 refs=sorted({ref for group in ['facts','actions'] for row in result[group][:3] for ref in row['evidence']})
 text='【供料分析草案，待人工审核】\n事实：'+'；'.join(r['text'] for r in result['facts'][:3])+'\n建议：'+'；'.join(r['text'] for r in result['actions'][:3])
 return text[:440]+'\n依据：'+','.join(refs)+'。仅为跟进说明，未执行生产操作。'

def analyze_supply(snapshot,model=None):
 if snapshot.get('promptVersion')!=PROMPT_VERSION:raise ToolError('供料提示协议版本不匹配')
 result=rules(snapshot);tools=SnapshotTools(snapshot)
 if model is None or not model.configured:return result
 baseline=copy.deepcopy(result)
 definitions=[dict(type='function',function=dict(name=n,description=t[0],parameters=dict(type='object',properties={},additionalProperties=False))) for n,t in tools.specs.items()]
 system=SYSTEM+'''
你分析的是固定供料批次。必须先调用全部提供的工具，再回答；有换批方案时也必须读取该固定方案。规程为项目演示资料。
最终content只返回JSON：{"hypotheses":[{"code":"给定允许假设编号","evidence":["已读取的有效证据编号"]}],"actionCodes":["允许动作编号，按优先级"]}。
每个假设的evidence必须包含该编号requiredEvidence列出的全部编号，且这些证据的status必须为ok；不能只引用其中一项。若无法满足就不选择该假设。
没有可支持假设时hypotheses为空。不生成自由文本指令；不得在工具参数改变批次、仓库、URL或身份。'''
 messages=[dict(role='system',content=system),dict(role='user',content=json.dumps(dict(question=snapshot.get('question',''),allowedActionCodes=result['allowedActionCodes'],allowedHypotheses={k:dict(description=HYPOTHESES[k],requiredEvidence=v) for k,v in result['allowedHypotheses'].items()}),ensure_ascii=False))]
 refs=set()
 try:
  for turn in range(4):
   answer=model.chat(messages,definitions);calls=answer.get('tool_calls') or []
   if not calls:
    if set(tools.calls)!=set(tools.specs):raise ToolError('缺少固定供料证据、换批方案或规程读取')
    if answer.get('_finishReason')=='length':raise ToolError('模型输出截断')
    content=(answer.get('content') or '').strip()
    if content.startswith('```'):content=content.removeprefix('```json').removeprefix('```').removesuffix('```').strip()
    data=json.loads(content)
    if not isinstance(data,dict) or set(data)-{'hypotheses','actionCodes'}:raise ToolError('供料模型结构无效')
    codes=data.get('actionCodes');hyp=data.get('hypotheses',[])
    if not isinstance(codes,list) or not codes or any(not isinstance(c,str) or c not in result['allowedActionCodes'] for c in codes) or not isinstance(hyp,list) or len(hyp)>4:raise ToolError('供料模型动作越界')
    chosen=[]
    for item in hyp:
     if not isinstance(item,dict) or set(item)!={'code','evidence'}:raise ToolError('供料模型假设结构无效')
     code=item['code'];evidence=item['evidence']
     if not isinstance(code,str) or code not in result['allowedHypotheses'] or not isinstance(evidence,list) or not evidence or any(not isinstance(r,str) or r not in refs for r in evidence) or not set(result['allowedHypotheses'][code])<=set(evidence):raise ToolError('供料模型假设缺少匹配证据')
     chosen.append(dict(code=code,text=HYPOTHESES[code],evidence=list(dict.fromkeys(evidence))))
    result['hypotheses']=chosen
    order=list(dict.fromkeys(codes+result['allowedActionCodes']))
    result['actions']=sorted(result['actions'],key=lambda r:order.index(r['code']))
    result.update(mode='llm',modelName=model.name,modelStatus='真实模型已读取供料证据并排列建议；假设待核对，所有显示文本由程序生成')
    result['draft']=draft(result);break
   if turn==3 or len(calls)>5:raise ToolError('供料工具轮次达到上限')
   messages.append(dict(role='assistant',content=answer.get('content'),tool_calls=calls))
   for call in calls:
    f=call['function'];name=f['name'];value=tools.invoke(name,json.loads(f.get('arguments') or '{}'))
    if name=='search_supply_procedures':refs.update(x['id'] for x in value)
    else:refs.update(x['id'] for x in value if x.get('status')=='ok')
    result['trace'].append(dict(tool=name,status='ok'))
    messages.append(dict(role='tool',tool_call_id=call['id'],content=json.dumps(value,ensure_ascii=False)))
  else:raise ToolError('供料模型未完成')
 except Exception as error:
  trace=result['trace'];result=baseline;result.update(trace=trace,fallbackReason=str(error) if isinstance(error,ToolError) else type(error).__name__,modelStatus='模型超时或协议/引用未通过，已保留规则诊断；未执行生产操作')
 result['toolCalls']=tools.calls
 return result
