"""Exception diagnosis over an immutable Java-authorized snapshot. No production write tools."""
import datetime as dt
import json
import re
from analysis import SYSTEM
from gateway import ToolError

PROMPT_VERSION='exception-v0.3.1'
ACTIONS={
 'RECONCILE':'核对原请求键对应回执，保留原命令，不换键重报。',
 'CONTACT_LEADER':'联系班组长或当前认领人跟进，必要时请主管升级对账。',
 'REVIEW_VERSION':'班组长核对版本、派工和数量，处理原因后批准当前版本；再由原提交人发送原命令。',
 'WAIT_LINKAGE':'等待并核对工时与进度联动，禁止通过重复报工补同步。',
 'CHECK_REVOCATION':'核对原报工已撤销、来源工时已作废和进度收敛，再按撤销结果关闭。',
 'CHECK_MATERIAL':'联系仓库或计划员核对定额和已领数量，缺少供应凭证时不承诺到货日期。',
 'CHECK_EVIDENCE':'补齐缺失或失败的实时证据后再判断，不根据缺失数据推断零产出或未执行。',
 'REVIEW_CLOSURE':'认领人审核回执、联动和处置记录，满足Java校验条件后人工关闭。'
}
TOOLS={
 'get_exception_evidence':('读取本次分析固定命令、异常和最近提交尝试',['E1','E2','E3']),
 'get_linkage_evidence':('读取原联动证据、当前工序及领料证据，失败须承认未知',['E4','E5','E6']),
 'search_procedures':('读取Java按异常类型、有效版本和检索词筛选的项目演示规程',[])
}

class SnapshotTools:
 def __init__(self,snapshot):
  self.snapshot=snapshot;self.evidence={e['id']:e for e in snapshot['evidence']};self.calls=[]
 def invoke(self,name,args):
  if name not in TOOLS or args!={}:raise ToolError('模型越过固定对象只读工具边界')
  self.calls.append(name)
  if name=='search_procedures':return self.snapshot['procedures']
  return [self.evidence[k] for k in TOOLS[name][1] if k in self.evidence]

def rules(snapshot):
 evidence={e['id']:e for e in snapshot['evidence']}
 def data(key):return evidence.get(key,{}).get('data') if evidence.get(key,{}).get('status')=='ok' else None
 c=data('E1') or {};case=data('E2') or {};op=data('E5');receipt=c.get('receipt') or {}
 result={'promptVersion':PROMPT_VERSION,'mode':'rules','modelStatus':'未配置模型，使用真实证据规则诊断，不是LLM回答',
         'facts':[],'hypotheses':[],'actions':[],'unknowns':[],'trace':[],
         'limitations':['证据来自不同读取时点，不构成跨服务一致快照。','模型原因假设未经业务确认；引用存在不等于结论正确。','只生成分析和草案，没有执行生产写操作。']}
 def add(group,code,text,refs):result[group].append({'code':code,'text':text,'evidence':refs})
 add('facts','COMMAND_STATE',f"原命令状态：{c.get('status','未知')}；生产提交曾尝试：{'是' if c.get('dispatched') else '否'}。",['E1'])
 if case:add('facts','CASE_STATE',f"异常处置：{case.get('status')}；认领人：{case.get('assignee_emp') or '未认领'}；升级级别：{case.get('attention_level',0)}。",['E2'])
 codes=[]
 if c.get('uncertain') or c.get('status')=='UNKNOWN':
  add('unknowns','RESULT_UNKNOWN','历史执行结果不确定；分页查无记录、后续拒绝或超时都不能证明从未入账。',['E1','E3'])
  codes=['RECONCILE','CONTACT_LEADER']
 elif receipt.get('revoked'):
  add('facts','REVOKED','匹配的原报工已撤销，不能作为有效产出或工时成功处理。',['E1'])
  codes=['CHECK_REVOCATION']
 elif c.get('status')=='ACCEPTED':
  add('facts','RECEIPT_CONFIRMED',f"原报工回执 {receipt.get('reportNo','未提供')} 已接收；工时 {c.get('labor_state','未知')}，进度 {c.get('progress_state','未知')}。",['E1'])
  codes=['REVIEW_CLOSURE'] if c.get('labor_state')=='CONFIRMED' and c.get('progress_state')=='OBSERVED' else ['WAIT_LINKAGE']
 elif c.get('status') in ('REGISTERED','REVIEW','REJECTED'):
  codes=['REVIEW_VERSION','CONTACT_LEADER']
 else:codes=['CHECK_EVIDENCE']
 if op:
  expected=c.get('reviewed_revision') if c.get('reviewed_revision') is not None else c.get('observed_revision')
  add('facts','CURRENT_OPERATION',f"当前工序状态 {op.get('status','未知')}，版本 {op.get('revision','未知')}；命令待核对版本 {expected}。",['E1','E5'])
  if op.get('revision') is not None and expected is not None and op['revision']!=expected:
   add('facts','VERSION_CHANGED','当前工序版本与命令基准不同；尚不能仅凭版本差异认定具体变更原因。',['E1','E5'])
 for eid,item in evidence.items():
  if item.get('status')!='ok':add('unknowns','TOOL_UNAVAILABLE',f"{item.get('tool',eid)}读取失败，此部分结论不能确认。",[eid])
 feeding=data('E6')
 if isinstance(feeding,list):
  missing=[r for r in feeding if isinstance(r.get('quotaQty'),(int,float)) and isinstance(r.get('issuedQty'),(int,float)) and r['quotaQty']>r['issuedQty']]
  if missing:
   add('facts','MATERIAL_INCOMPLETE','投料凭证显示至少一项物料尚未按定额领齐；不能据此推断供应到货日期。',['E6']);codes.append('CHECK_MATERIAL')
 if not op:codes.append('CHECK_EVIDENCE')
 for code in dict.fromkeys(codes):add('actions',code,ACTIONS[code],['E1'] if code!='CHECK_MATERIAL' else ['E6'])
 result['allowedActionCodes']=[r['code'] for r in result['actions']]
 result['draft']=draft(result)
 return result

def draft(result):
 facts='；'.join(r['text'] for r in result['facts'][:2])
 steps='；'.join(r['text'] for r in result['actions'][:2])
 refs=sorted({ref for group in ['facts','actions'] for row in result[group][:2] for ref in row['evidence']})
 return ('【分析草案，待人工审核】\n事实：'+facts+'\n建议：'+steps+'\n依据：'+','.join(refs)+'。本说明不代表执行生产操作。')[:500]

def validate_answer(answer,allowed_refs,allowed_actions):
 if not isinstance(answer,dict):raise ToolError('模型结构无效')
 hypotheses=answer.get('hypotheses',[]);codes=answer.get('actionCodes',[])
 if not isinstance(hypotheses,list) or len(hypotheses)>5 or not isinstance(codes,list) or not codes or any(c not in allowed_actions for c in codes):raise ToolError('模型建议超出当前允许动作')
 for item in hypotheses:
  if not isinstance(item,dict) or not isinstance(item.get('text'),str) or not 1<=len(item['text'])<=500:raise ToolError('假设格式无效')
  refs=item.get('evidence')
  if not isinstance(refs,list) or not refs or any(not isinstance(r,str) or r not in allowed_refs for r in refs):raise ToolError('模型引用无效')
  for match in re.finditer(r'换键|再次报工|重新报工|自动关闭|直接关闭|执行SQL|已批准|已完成派工|https?://',item['text'],re.I):
   prefix=item['text'][:match.start()]
   if not re.search(r'(禁止|不能|不得|不应|不可|不要|避免|不允许|无需)[^，。；！？]{0,12}$',prefix):raise ToolError('模型假设包含未经确认的动作')
 return hypotheses,list(dict.fromkeys(codes))

def analyze_exception(snapshot,model=None):
 if snapshot.get('promptVersion')!=PROMPT_VERSION:raise ToolError('提示协议版本不匹配')
 result=rules(snapshot);tools=SnapshotTools(snapshot)
 if model is None or not model.configured:return result
 definitions=[{'type':'function','function':{'name':n,'description':entry[0],'parameters':{'type':'object','properties':{},'additionalProperties':False}}} for n,entry in TOOLS.items()]
 system=SYSTEM+'''\n你分析的是固定异常证据。必须先调用search_procedures，再回答。规程仅为项目演示，不是航空标准。
最终content必须是JSON对象：{"hypotheses":[{"text":"明确标注为待确认的可能原因","evidence":["E5","DEMO-VERSION@1.0"]}],"actionCodes":["给定允许列表中的动作"]}。
事实已由程序根据证据产生，不要改写为新事实。缺少依据时hypotheses可为空。不能给出允许动作之外的执行步骤或声称已完成操作。'''
 messages=[{'role':'system','content':system},{'role':'user','content':json.dumps({'question':snapshot.get('question',''),'command':tools.evidence['E1'],'allowedActionCodes':result['allowedActionCodes']},ensure_ascii=False)}]
 allowed_refs={'E1'}
 try:
  for turn in range(4):
   answer=model.chat(messages,definitions);calls=answer.get('tool_calls') or []
   if not calls:
    if 'search_procedures' not in tools.calls:raise ToolError('缺少规程检索步骤')
    if answer.get('_finishReason')=='length':raise ToolError('模型输出达到长度上限')
    text=(answer.get('content') or '').strip()
    if text.startswith('```'):text=re.sub(r'^```(?:json)?\s*|\s*```$','',text.strip())
    hypotheses,codes=validate_answer(json.loads(text),allowed_refs,set(result['allowedActionCodes']))
    result['hypotheses']=[{'code':'MODEL_HYPOTHESIS','text':item['text'],'evidence':item['evidence']} for item in hypotheses]
    result.update(mode='llm',modelStatus='真实模型辅助分析；原因假设待确认，草案仍需人工审核',modelName=model.name)
    # Keep deterministic fact/action wording. The model selects only allowed action identifiers.
    result['actions']=[r for r in result['actions'] if r['code'] in codes];result['draft']=draft(result)
    break
   if turn==3 or len(calls)>3:raise ToolError('工具调用达到上限')
   messages.append({'role':'assistant','content':answer.get('content'),'tool_calls':calls})
   for call in calls:
    f=call['function'];name=f['name'];value=tools.invoke(name,json.loads(f.get('arguments') or '{}'))
    if name=='search_procedures':allowed_refs.update(r['id'] for r in value)
    else:allowed_refs.update(r['id'] for r in value if r.get('status')=='ok')
    result['trace'].append({'tool':name,'status':'ok'})
    messages.append({'role':'tool','tool_call_id':call['id'],'content':json.dumps(value,ensure_ascii=False)})
  else:raise ToolError('模型未返回结果')
 except Exception as error:
  reason=str(error) if isinstance(error,ToolError) else type(error).__name__
  result.update(mode='rules',fallbackReason=reason,modelStatus='模型超时、响应或引用未通过校验，已回退规则诊断；未执行生产操作')
 result['toolCalls']=tools.calls
 return result
