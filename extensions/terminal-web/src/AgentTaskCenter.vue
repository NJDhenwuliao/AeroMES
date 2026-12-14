<template>
 <div class="shell task-shell">
  <div class="module-content">
    <div class="intro"><div><p class="eyebrow">SUPPLY ASSURANCE / AGENT</p><h1>供料保障任务</h1><p class="muted">围绕一个批次，调查影响、准备处置、核对结果。</p></div><button class="secondary" @click="refresh" :disabled="busy">刷新任务</button></div>
    <p v-if="notice" class="notice" role="alert">{{notice}}</p>
    <p v-if="pending && !busy" class="notice"><b>本次请求结果待核对</b> · 原内容已保存在当前浏览器。<button class="secondary" @click="sendPending" :disabled="busy">按原内容重试 / 核对</button></p>
    <div class="task-layout">
     <aside>
      <section class="panel"><h2>新建任务</h2><form @submit.prevent="create"><label>批次编号<input v-model="draft.lotId" required placeholder="从供料中心选择批次，或粘贴批次 UUID"></label><label>业务目标<textarea v-model="draft.question" required maxlength="1000" placeholder="如：核对冻结影响，为尚未发出的数量准备换批方案"></textarea></label><label>处理范围<select v-model="draft.intent" aria-label="处理范围"><option value="DIAGNOSE">调查与建议</option><option v-if="writer" value="PREPARE">调查并准备换批草案</option><option v-if="writer" value="COMPARE">比较三种换批策略</option></select></label><p class="hint">草案不会占用库存。执行前需核对具体方案并确认。</p><button class="primary" :disabled="busy || !!pending">开始任务</button></form></section>
      <section class="panel"><h2>我的最近任务</h2><button v-for="item in runs" :key="item.id" class="task-list-item" :class="run?.id===item.id?'selected':''" @click="open(item.id)" :disabled="busy"><span class="badge">{{label(item.status)}}</span><b>{{item.question}}</b><small>{{time(item.createdAt)}}</small></button><p v-if="!runs.length" class="hint">从批次详情进入，开始第一个调查任务。</p></section>
     </aside>
     <section v-if="run" class="task-detail">
      <article class="panel"><div class="panel-heading"><h2>{{run.question}}</h2><span class="badge">{{label(run.status)}}</span></div><p class="hint">任务 {{short(run.id)}} · 第 {{run.generation+1}} 轮 · 模型请求 {{run.modelCalls}}/4 · 工具 {{run.toolCalls}}/16</p><p v-if="run.riskFollowupId" class="hint">来源：<RouterLink to="/supply-risks">供料风险待办</RouterLink> · {{short(run.riskFollowupId)}}</p><p v-if="run.message" class="notice">{{run.message}}</p><p v-if="['QUEUED','RUNNING'].includes(run.status)" class="task-progress" role="status">正在跟进 · {{events.at(-1)?.message || '等待下一步业务进度'}}</p><p v-if="streamError" class="hint">进度连接正在恢复，已保存的步骤仍可查看。</p>
       <div v-if="decision && run.checkpoint?.investigationVersion!==2" class="decision"><b>{{decision.mode==='llm'?'模型选择调查路径':'规则路径'}} · {{routeLabel(decision.effectiveRoute || decision.route)}}</b><p class="hint">{{decision.protocol==='UNCERTAIN_NO_AUTO_RETRY'?'上次模型响应未确认，本任务用规则继续，不自动重复请求。':decision.protocol==='INVALID_RULE_FALLBACK'?'模型协议未通过校验，已使用规则路径。':'程序会补齐必要证据，防止遗漏已发追溯或源状态核对。'}}</p></div>
       <p v-if="run.report?.message" class="notice">{{run.report.message}}</p><div v-for="(f,i) in (run.report?.verificationVersion===2?[]:run.report?.facts)" :key="i" class="task-fact">{{f.text}} <a v-for="e in f.evidence" :key="e" :href="'#'+e">[{{e}}]</a></div>
       <div class="center-actions"><button v-if="run.status==='NEEDS_AUTH'" class="primary" @click="transition('resume')" :disabled="blocked">重新授权并继续</button><button v-if="['NEEDS_AUTH','WAITING_INPUT','WAITING_PLAN','WAITING_CONFIRMATION','NEEDS_REPLAN','COMPLETED','FAILED'].includes(run.status)" class="secondary" @click="transition('resume',true)" :disabled="blocked">重新取证和试算</button><button v-if="!['VERIFYING','COMPLETED','CANCELLED'].includes(run.status)" class="quiet" @click="transition('cancel')" :disabled="blocked">停止任务</button><RouterLink class="nav-link" :to="'/supply?lot='+run.lotId">查看源批次</RouterLink></div>
      </article>
      <article v-if="run.status==='WAITING_INPUT'" class="panel"><h2>选择本轮要处理的预留</h2><p class="hint">本任务只准备一笔正式预留的全部未发数量。{{run.checkpoint.truncated?'候选仅展示前10条，其他预留请从源页面另建任务。':''}}</p><label v-for="c in run.checkpoint.candidates" :key="c.handle" class="candidate"><input type="radio" name="candidate" v-model="selected" :value="c.handle"><span><b>{{c.woNo}}</b><small>该批次未发 {{c.outstandingQty}} · 已发 {{c.issuedQty}} · {{short(c.reservationId)}}</small></span></label><button class="primary" @click="transition('resume',false,selected)" :disabled="blocked || !selected">为所选预留准备方案</button></article>
      <PlanComparisonPanel v-if="run.checkpoint?.comparison?.options" :key="run.id+':'+run.generation" :run="run" :token="token" :user="user" :disabled="busy || !!pending" @changed="comparisonChanged" @pending="selectionPending=$event" /><article v-if="proposal" class="panel"><h2>具体换批方案 · {{action?.status==='APPLIED'?'已执行':action?.status==='REJECTED'?'依据已变化':proposal.effectiveStatus==='READY'?'待核对':proposal.effectiveStatus}}</h2><p class="hint">工单 {{proposal.sourceSnapshot?.woNo}} · 本次承接整笔预留未发 {{proposal.quantity}} {{proposal.sourceSnapshot?.unit}} · 有效至 {{time(proposal.expiresAt)}}</p><p class="notice">已发料来源保留，质量冻结独立跟进。方案未提前占用目标库存。</p><p v-if="proposal.blockReason" class="notice">{{proposal.blockReason}} <span v-if="proposal.shortageQty"> · 缺口 {{proposal.shortageQty}}</span></p><div class="supply-table-wrap"><table class="supply-table"><thead><tr><th>目标批次</th><th>数量</th><th>保留原占用</th><th>选择依据</th></tr></thead><tbody><tr v-for="line in proposal.lines" :key="line.id"><td>{{line.supplierLot}}<small>{{line.location}} · {{line.expiresOn || '无有效期'}}</small></td><td>{{line.quantity}}</td><td>{{line.keptQty}}</td><td>{{line.selectionReason}}</td></tr></tbody></table></div>
       <template v-if="writer && run.status==='WAITING_CONFIRMATION' && action?.status==='READY'"><label>确认原因<textarea v-model="reason" maxlength="500" :disabled="blocked"></textarea></label><label class="supply-check"><input type="checkbox" v-model="confirmed" :disabled="blocked">我已核对批次和数量，确认按此方案整体换批</label><button class="primary" @click="confirm" :disabled="blocked || !reason.trim() || !confirmed || expired">{{expired?'方案已过期，请重新试算':'确认并执行本方案'}}</button></template>
       <template v-if="run.status==='VERIFYING'"><p class="notice">供料事务结果尚未确认。请沿用原方案和原原因核对，原库存命令号保持不变。</p><button class="primary" @click="confirm" :disabled="busy">核对原执行结果</button></template>
      </article>
      <article v-if="run.report?.execution" class="panel"><h2>供料执行回执已确认</h2><p>承接预留 {{run.report.execution.targetReservationId}}</p><p class="hint">供料承接已完成；原质量冻结状态请在批次页面独立跟进。</p>
        <RouterLink v-if="canRecover && proposal?.sourceSnapshot?.woNo" class="nav-link" :to="{name:'factory',query:{wo:proposal.sourceSnapshot.woNo,recoveryRun:run.id}}">用回执复查交付条件</RouterLink>
      </article>
      <InvestigationTrace :run="run" /><AgentKnowledgePanel :key="run.id" :run="run" :token="token" :user="user" @refresh="reload" /><article class="panel"><h2>已保存的业务步骤</h2><ol class="task-events"><li v-for="e in visibleEvents" :key="e.id"><span>{{time(e.createdAt)}}</span><b>{{e.message}}</b></li></ol><button v-if="events.length>8" class="quiet" @click="showAllEvents=!showAllEvents">{{showAllEvents?'收起历史步骤':'查看全部 '+events.length+' 条步骤'}}</button><p v-if="!events.length" class="hint">正在恢复历史事件…</p></article>
      <article class="panel"><h2>证据与范围</h2><details v-for="step in toolSteps" :key="step.generation+step.stepKey" :id="step.generation===run.generation?step.result?.evidenceId:undefined"><summary>{{step.result?.evidenceId || step.stepKey}} · {{step.stepKey.startsWith('knowledge_')?'知识检索':toolLabel(step.result?.tool)}} · {{step.status}} · 第 {{step.generation+1}} 轮 · {{time(step.completedAt)}}</summary><pre>{{JSON.stringify(step.result?.data ?? step.result,null,2)}}</pre></details><p v-for="text in run.report?.limitations" :key="text" class="hint">{{text}}</p></article>
     </section>
     <section v-else class="panel empty">选择一项任务，查看进度、证据和可执行的下一步。</section>
    </div>
  </div>
 </div>
</template>
<script setup>
import {useModuleSession} from './session.js'
import {computed,onMounted,onBeforeUnmount,reactive,ref} from 'vue'
import {call} from './api.js'
import {consumeEvents} from './agentEvents.js'
import AgentKnowledgePanel from './AgentKnowledgePanel.vue'
import PlanComparisonPanel from './PlanComparisonPanel.vue'
import InvestigationTrace from './InvestigationTrace.vue'
const {user,token}=useModuleSession()
const busy=ref(false),notice=ref(''),runs=ref([]),run=ref(null),pending=ref(null),events=ref([]),streamError=ref(false),selected=ref(''),reason=ref(''),confirmed=ref(false),clock=ref(Date.now())
const launchParams=new URLSearchParams(location.search)
const draft=reactive({lotId:launchParams.get('lotId')||'',question:'核对批次风险及受影响的预留，为未发数量准备处置依据。',intent:launchParams.get('intent')==='COMPARE'?'COMPARE':'DIAGNOSE'})
const showAllEvents=ref(false)
const visibleEvents=computed(()=>showAllEvents.value?events.value:events.value.slice(-8))
const writer=computed(()=>user.value?.roles.some(r=>['ADMIN','PLANNER','TEAM_LEADER'].includes(r)))
const canRecover=computed(()=>user.value?.roles.some(r=>['ADMIN','TEAM_LEADER','SUPERVISOR'].includes(r)))
const selectionPending=ref(false)
const blocked=computed(()=>busy.value||!!pending.value||selectionPending.value)
const proposal=computed(()=>run.value?.checkpoint?.proposal),decision=computed(()=>run.value?.checkpoint?.decision)
const action=computed(()=>run.value?.actions?.find(a=>a.generation===run.value.generation))
const expired=computed(()=>proposal.value?.expiresAt && new Date(proposal.value.expiresAt).getTime()<clock.value)
const toolSteps=computed(()=>run.value?.steps?.filter(s=>s.kind==='TOOL')||[])
const label=s=>({QUEUED:'排队中',RUNNING:'调查中',WAITING_INPUT:'待选择预留',WAITING_PLAN:'待选择方案',WAITING_CONFIRMATION:'待人工确认',NEEDS_AUTH:'待原用户继续',NEEDS_REPLAN:'需重新试算',VERIFYING:'执行结果待核对',COMPLETED:'已完成',FAILED:'调查未完成',CANCELLED:'已停止'}[s]||s)
const routeLabel=s=>({IMPACT:'调查供料影响',SYNC:'核对消息与投影',QUALITY:'核对质量规程'}[s]||s)
const toolLabel=s=>({get_lot:'源批次状态',get_impact:'影响与候选',trace_issued:'已发料去向',get_messages:'消息与投影',search_procedures:'有效演示规程',prepare_reallocation:'换批试算'}[s]||s||'执行中')
const short=s=>s?.slice(0,8)||'—',time=s=>s?new Date(s).toLocaleString('zh-CN',{hour12:false}):'—'
const api=(path='',method='GET',body)=>call('/ext/agent-runs'+path,token.value,method,body)
const pendingKey=()=> 'aero-agent-task-pending-'+user.value.userId
function restore(){try{pending.value=JSON.parse(sessionStorage.getItem(pendingKey()))}catch{pending.value=null}}
function persist(value){if(value)sessionStorage.setItem(pendingKey(),JSON.stringify(value));else sessionStorage.removeItem(pendingKey());pending.value=value}
let alive=true,stream=null,streamGeneration=0,timer=null,initialRun=new URLSearchParams(location.search).get('run')
function stopStream(){streamGeneration++;stream?.abort();stream=null}
async function refresh(){try{runs.value=await api();if(run.value)await reload();else if(pending.value?.runId)await open(pending.value.runId);else if(initialRun){const id=initialRun;initialRun=null;await open(id)}else if(runs.value.length)await open(runs.value[0].id)}catch(e){notice.value=e.message}}
async function reload(){const id=run.value?.id,current=token.value;if(!id)return;const result=await api('/'+id);if(alive&&run.value?.id===id&&current===token.value&&result.version>=run.value.version)run.value=result}
async function open(id){stopStream();try{const current=token.value,result=await api('/'+id);if(!alive||current!==token.value)return;run.value=result;events.value=[];showAllEvents.value=false;selected.value='';confirmed.value=false;reason.value=action.value?.reason||'';connect(id)}catch(e){notice.value=e.message}}
async function connect(id){const generation=++streamGeneration;let cursor='0';streamError.value=false
 while(alive&&generation===streamGeneration&&token.value&&run.value?.id===id){
  stream=new AbortController()
  try{const response=await fetch('/ext/agent-runs/'+id+'/events?after='+cursor,{headers:{Authorization:'Bearer '+token.value},signal:stream.signal,cache:'no-store'});await consumeEvents(response,(eventId,event)=>{if(generation!==streamGeneration)return;cursor=eventId;if(!events.value.some(e=>String(e.id)===eventId))events.value=[...events.value,event].slice(-150);streamError.value=false;reload().catch(()=>{})},stream.signal)}catch{if(generation===streamGeneration)streamError.value=true}
  if(generation!==streamGeneration)break
  await new Promise(resolve=>setTimeout(resolve,1500))
 }
}
async function submit(path,body,runId){try{persist({path,body:{requestId:crypto.randomUUID(),...body},runId})}catch{notice.value='无法保存原请求，尚未提交。请检查浏览器存储。';return}await sendPending()}
async function create(){if(blocked.value)return;await submit('',{lotId:draft.lotId.trim(),question:draft.question.trim(),intent:draft.intent},null)}
async function transition(operation,replan=false,handle=null){if(blocked.value)return;await submit('/'+run.value.id+'/'+operation,{version:run.value.version,replan,handle},run.value.id)}
function comparisonChanged(result){run.value=result;confirmed.value=false;notice.value='已选具体方案，请核对原因后确认执行。'}
async function confirm(){if(busy.value||!action.value)return;if(pending.value){await sendPending();return}const a=action.value;if(run.value.status!=='VERIFYING'&&(!confirmed.value||expired.value))return;await submit('/'+run.value.id+'/confirm',{actionId:a.id,planHash:a.planHash,reason:a.reason||reason.value.trim()},run.value.id)}
async function sendPending(){if(!pending.value)return;busy.value=true;const p=pending.value,current=token.value
 try{const result=await api(p.path,'POST',p.body);if(!alive||current!==token.value)return;persist(null);notice.value='请求结果已确认。';if(run.value?.id===result.id){run.value=result;confirmed.value=false}else await open(result.id);runs.value=await api()}
 catch(e){notice.value=e.message;if(!e.uncertain&&e.code!=='AUTH')persist(null);if(run.value)await reload().catch(()=>{})}finally{busy.value=false}
}
onMounted(()=>{timer=setInterval(()=>{clock.value=Date.now();if(run.value&&['RUNNING','QUEUED','VERIFYING'].includes(run.value.status))reload().catch(()=>{})},5000);if(user.value){restore();refresh()}})
onBeforeUnmount(()=>{alive=false;stopStream();clearInterval(timer)})
</script>
<style scoped>
.task-shell{max-width:1500px}.task-layout{display:grid;grid-template-columns:320px minmax(0,1fr);gap:22px;align-items:start}.task-layout aside,.task-detail{display:grid;gap:18px;min-width:0}.task-layout .panel{min-width:0;overflow-wrap:anywhere}.task-layout h2{font-size:18px}.task-layout textarea{width:100%;min-height:90px;padding:10px;border:1px solid var(--line);border-radius:7px;font:inherit}.task-layout select,.task-layout input{max-width:100%}.task-list-item{display:grid;gap:8px;text-align:left;width:100%;padding:14px;margin-top:10px;background:var(--surface,#fff);border:1px solid var(--line);border-radius:9px;color:inherit}.task-list-item.selected{border-color:var(--accent,#28756b);background:#edf6f2}.task-layout aside>.panel:last-child{max-height:650px;overflow:auto}.task-list-item small{color:var(--muted)}.task-fact,.decision{padding:12px 0;border-bottom:1px solid var(--line)}.task-fact a{font-size:12px;color:#176b59}.task-events{list-style:none;padding:0;display:grid;gap:14px}.task-events li{display:grid;grid-template-columns:150px minmax(0,1fr);gap:10px;font-size:13px}.task-events span{color:var(--muted)}.task-progress{padding:14px;background:#eaf5ef;border-left:3px solid #237259}.candidate{display:flex;gap:12px;align-items:center;padding:14px;border:1px solid var(--line);border-radius:8px}.candidate input{width:auto}.candidate small{display:block;margin-top:5px}.task-layout details{padding:12px 0;border-bottom:1px solid var(--line)}.task-layout summary{cursor:pointer}.task-layout pre{max-height:420px;overflow:auto;font-size:12px;white-space:pre-wrap;word-break:break-all}.task-layout .center-actions{flex-wrap:wrap}
@media(max-width:850px){.task-layout{grid-template-columns:minmax(0,1fr)}.task-detail{grid-row:1}.task-layout aside{grid-template-columns:repeat(2,minmax(0,1fr))}}
@media(max-width:550px){.task-layout aside{grid-template-columns:minmax(0,1fr)}.task-events li{grid-template-columns:1fr}.task-shell .top{flex-wrap:wrap}.task-layout .panel-heading{flex-wrap:wrap}.task-layout .panel{padding:16px}.task-layout .badge{white-space:normal}}
</style>
