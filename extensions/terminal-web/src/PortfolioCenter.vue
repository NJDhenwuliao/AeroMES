<template>
 <div class="shell portfolio">
  <div class="module-content">
    <div class="intro"><div><p class="eyebrow">SUPPLY ASSURANCE / TRIAGE</p><h1>供料风险分诊</h1>
     <p class="muted">先看缺口、冻结和历史计划日期，再选最多三笔需求交给 Agent 核对。</p></div>
     <button class="secondary" @click="load" :disabled="busy">刷新风险</button>
    </div>
    <p v-if="notice" class="notice" role="alert">{{notice}}</p>
    <p v-if="pending" class="notice">任务发起结果待核对。<button class="secondary" @click="send" :disabled="busy">核对原分诊请求</button></p>
    <div class="portfolio-layout">
     <section class="panel risk-board">
      <h2>当前供料风险</h2>
      <form class="risk-filters" @submit.prevent="load">
       <label>扩展仓库<select v-model="warehouse" :disabled="busy || !!pending"><option value="">全部授权仓库</option><option v-for="w in warehouses" :key="w.code" :value="w.code">{{w.name}}</option></select></label>
       <label>工单号<input v-model.trim="workOrder" maxlength="60" placeholder="按完整工单号筛选" :disabled="busy || !!pending"></label>
       <button class="secondary" :disabled="busy || !!pending">筛选</button>
      </form>
      <p class="hint">计算于 {{time(board?.asOf)}}。日期来自需求引用快照，当前交付日期需单独回查。</p>
      <p v-if="board?.truncated" class="notice">仅列出前 40 项，可按仓库或工单筛选。共享库存缺口按整池需求计算。</p>
      <p v-if="board && !board.records.length" class="empty">当前筛选范围没有待覆盖的已批准需求。</p>
      <article v-for="r in board?.records" :key="r.id" class="risk-card">
       <div class="panel-heading">
        <label class="supply-check"><input type="checkbox" v-model="selected" :value="r.id" @change="$event.target.checked ? picked.set(r.id,r) : picked.delete(r.id)" :disabled="busy || !!pending || (selected.length>=3 && !selected.includes(r.id))" :aria-label="'选择 '+r.woNo+' '+r.materialCode"><b>{{r.woNo}}</b></label>
        <span class="badge">P{{r.priority}} · {{rank[r.priority]}}</span>
       </div>
       <p class="muted">{{r.materialCode}} · {{r.warehouseCode}}</p>
       <dl class="facts">
        <dt>需求 / 已发 / 可发预留</dt><dd>{{r.quantity}} / {{r.issuedQty}} / {{r.readyQty}} {{r.unit}}</dd>
        <dt>未覆盖 / 单笔缺口</dt><dd>{{r.uncoveredQty}} / {{r.individualGapQty}} {{r.unit}}</dd>
        <dt>受阻正式 / 临时占用</dt><dd>{{r.blockedQty}} / {{r.heldQty}} {{r.unit}}</dd>
        <dt>共享自由库存 / 池缺口</dt><dd>{{r.freeQty}} / {{r.poolGapQty}} {{r.unit}}（{{r.poolOrderCount}} 笔待覆盖）</dd>
        <dt>补料待到 / 已过预计日</dt><dd>{{r.inboundQty}} / {{r.lateInboundQty}} {{r.unit}}</dd>
        <dt>引用计划完工日</dt><dd>{{r.quotedDueOn || '未知'}}</dd>
       </dl>
       <RouterLink :to="'/supply?requirement='+r.id">查看扩展需求</RouterLink>
      </article>
     </section>
     <aside>
      <section class="panel">
       <h2>让 Agent 核对下一步</h2>
       <form @submit.prevent="start">
        <label>分诊目标<textarea v-model="goal" required maxlength="500" :disabled="busy || !!pending"></textarea></label>
       <p class="hint">已选 {{selected.length}} / 3。供料数量和顺序由程序计算。</p>
       <ul v-if="selected.length" class="selection"><li v-for="id in selected" :key="id">{{picked.get(id)?.woNo}} / {{picked.get(id)?.materialCode}} <button type="button" class="quiet" :disabled="busy || !!pending" @click="unpick(id)">移除</button></li></ul>
        <button class="primary" :disabled="busy || !!pending || !selected.length || !goal.trim() || active">发起分诊</button>
       </form>
      </section>
      <section v-if="run" class="panel" aria-label="分诊结果" aria-live="polite" :data-run-id="run.id">
       <div class="panel-heading"><h2>分诊结果</h2><span class="badge">{{statuses[run.status]}}</span></div>
       <p v-if="active" class="hint">正在核对已选风险。关闭页面后可从最近分诊找回。</p>
       <p v-if="run.result">{{run.result.message}}</p>
       <template v-if="decision && focus">
        <p class="hint">{{decision.mode==='llm'?'模型选证':'规则选证'}} · {{decision.focus}} · {{focus.woNo}} / {{focus.materialCode}}</p>
        <h3>{{actions[decision.action]}}</h3>
        <p class="hint">核对时间 {{time(run.result.checkedAt)}} · 来源需求版本 {{focus.version}}</p>
        <p v-if="run.result.schedule">当前计划完工日：{{run.result.schedule.planEndDate || '未知'}}<span v-if="run.result.schedule.orderStatus"> · {{run.result.schedule.orderStatus}}</span></p>
        <p v-if="run.result.lotEvidence">源批次状态版本 {{run.result.lotEvidence.version ?? '未知'}}</p>
        <p v-if="run.result.freshness==='MATCHED' && decision.action==='CHECK_INBOUND'">共享补料待到 {{focus.inboundQty}} {{focus.unit}}，最早预计日 {{focus.nextExpectedOn || '未知'}}。待到量未计入可发库存。</p>
        <p v-if="run.result.freshness==='MATCHED' && decision.action==='CHECK_SHARED_STOCK'">同池 {{focus.poolOrderCount}} 笔需求待覆盖 {{focus.poolUncoveredQty}} {{focus.unit}}，自由库存 {{focus.freeQty}} {{focus.unit}}，池缺口 {{focus.poolGapQty}} {{focus.unit}}。</p>
        <p v-if="run.result.freshness==='MATCHED'">
         <RouterLink v-if="run.result.lotEvidence?.status==='FROZEN_AT_READ'" :to="'/agent-tasks?lotId='+run.result.lotEvidence.lotId">进入单批次 Agent 调查 →</RouterLink>
         <RouterLink v-else :to="'/supply?requirement='+focus.id">查看对应需求 →</RouterLink>
        </p>
        <ol><li v-for="step in run.result.trace" :key="step.step">{{step.message}}</li></ol>
       </template>
      </section>
      <section class="panel">
       <h2>我的最近分诊</h2>
       <button v-for="item in history" :key="item.id" class="task" :disabled="busy" @click="open(item.id)"><b>{{item.goal}}</b><span>{{statuses[item.status]}}</span></button>
       <p v-if="!history.length" class="hint">暂无分诊记录。</p>
      </section>
     </aside>
    </div>
  </div>
 </div>
</template>

<script setup>
import {useModuleSession} from './session.js'
import {computed,onBeforeUnmount,onMounted,reactive,ref} from 'vue'
import {call} from './api.js'
function stored(k){try{return JSON.parse(sessionStorage.getItem(k))}catch{return null}}
const {user,token}=useModuleSession()
const board=ref(null),warehouses=ref([]),warehouse=ref(''),workOrder=ref(''),selected=ref([]),picked=reactive(new Map()),goal=ref('找出最该先核对的一笔风险，并说明下一步查什么。')
const history=ref([]),run=ref(null),pending=ref(null),busy=ref(false),notice=ref('')
const active=computed(()=>['QUEUED','RUNNING'].includes(run.value?.status))
const decision=computed(()=>run.value?.result?.decision)
const focus=computed(()=>decision.value && run.value.snapshot.records[Number(decision.value.focus.slice(1))-1])
const rank={1:'引用日期已过且有明显阻塞',2:'冻结 / 临近日期',3:'库存或到货缺口',4:'共享库存竞争',5:'待配料'}
const actions={TRACE_FROZEN:'跟进冻结批次',CHECK_SHARED_STOCK:'核对共享库存竞争',CHECK_INBOUND:'核对待到补料',CHECK_SCHEDULE:'核对当前工单计划',CHECK_REQUIREMENT:'核对需求和预留'}
const statuses={QUEUED:'已登记',RUNNING:'核对中',COMPLETED:'已完成',INTERRUPTED:'已中断'}
const time=s=>s?new Date(s).toLocaleString('zh-CN',{hour12:false}):'—'
const api=(p,m,b)=>call(p,token.value,m,b)
const pendingKey=()=> 'aero-portfolio-pending-'+user.value.userId
let timer,alive=true,polling=false
function persist(value){
 if(value)sessionStorage.setItem(pendingKey(),JSON.stringify(value))
 else sessionStorage.removeItem(pendingKey())
 pending.value=value
}
function unpick(id){selected.value=selected.value.filter(x=>x!==id);picked.delete(id)}
async function load(){
 busy.value=true;notice.value=''
 try{
  const query=new URLSearchParams()
  if(warehouse.value)query.set('warehouse',warehouse.value)
  if(workOrder.value)query.set('woNo',workOrder.value)
  board.value=await api('/ext/supply-portfolio?'+query)
 }catch(e){notice.value=e.message;board.value=null}
 finally{busy.value=false}
}
async function histories(){const current=token.value;const rows=await api('/ext/portfolio-runs');if(alive&&token.value===current)history.value=rows}
async function open(id){
 const current=token.value
 try{const result=await api('/ext/portfolio-runs/'+id);if(alive&&token.value===current)run.value=result}
 catch(e){if(alive&&token.value===current)notice.value=e.message}
}
async function init(){
 pending.value=stored(pendingKey())
 await load()
 busy.value=true
 try{
  warehouses.value=await api('/supply-api/warehouses');await histories()
  if(history.value.length)await open(history.value[0].id)
 }catch(e){notice.value=e.message}finally{busy.value=false}
}
async function start(){
 if(busy.value||pending.value||!selected.value.length||active.value)return
 try{persist({requestId:crypto.randomUUID(),requirementIds:[...selected.value],goal:goal.value.trim()})}
 catch{notice.value='无法保存原请求，本次未提交。';return}
 await send()
}
async function send(){
 if(!pending.value||busy.value)return
 busy.value=true;notice.value=''
 try{run.value=await api('/ext/portfolio-runs','POST',pending.value);persist(null);await histories()}
 catch(e){notice.value=e.message;if(!e.uncertain&&e.code!=='AUTH')persist(null)}
 finally{busy.value=false}
}
onMounted(()=>{
 if(user.value)init()
 timer=setInterval(async()=>{
  if(!active.value||busy.value||polling)return
  const id=run.value.id,current=token.value
  polling=true
  try{const result=await api('/ext/portfolio-runs/'+id);if(alive&&current===token.value&&run.value?.id===id){run.value=result;if(!active.value)await histories()}}
  catch(e){if(alive&&current===token.value){notice.value=e.message;if(!e.uncertain)run.value=null}}
  finally{polling=false}
 },2000)
})
onBeforeUnmount(()=>{alive=false;clearInterval(timer)})
</script>

<style scoped>
.portfolio .top,.portfolio .panel-heading,.portfolio .intro{flex-wrap:wrap}
.portfolio-layout{display:grid;grid-template-columns:minmax(0,1.4fr) minmax(0,1fr);gap:20px;align-items:start}
.portfolio aside{display:grid;gap:14px;min-width:0}
.portfolio .panel{min-width:0;overflow-wrap:anywhere}
.risk-card{border-top:1px solid var(--line);padding:16px 0}
.risk-card label{margin:0}
.risk-card a,.portfolio aside a{color:#075b4f}
.portfolio li{margin:8px 0}
.risk-filters{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,150px),1fr));gap:10px;align-items:end}
.risk-filters label{margin:0}
.selection button{color:#075b4f}
@media(max-width:860px){.portfolio-layout{grid-template-columns:minmax(0,1fr)}}
</style>
