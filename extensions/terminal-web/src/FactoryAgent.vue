<template>
  <div class="factory-shell">
    <header class="factory-title">
      <div><h1>工厂运营 Agent</h1><p class="muted">问我工单进度、供料、现场异常和经营指标，也可以接着上一问追查。</p></div>
      <button class="secondary" type="button" :disabled="loading || busy || active" @click="reset">新对话</button>
    </header>
    <div class="factory-layout">
      <aside class="panel factory-history" aria-label="对话记录">
        <h2>本次对话</h2>
        <p v-if="!history.length" class="muted">还没有问题</p>
        <button v-for="item in history" :key="item.id" type="button" class="quiet history-item"
          :class="{selected: item.id === latest?.id}" @click="scrollToTurn(item.id)">
          <span>{{item.question}}</span><small>{{states[item.status]}}</small>
        </button>
      </aside>
      <section class="panel factory-dialog" aria-label="工厂问答">
        <div v-if="!turns.length && !loading" class="factory-examples">
          <h2>你想先查什么？</h2>
          <button v-for="example in examples" :key="example" class="secondary" type="button" @click="draft=example">{{example}}</button>
        </div>
        <FactoryRecoveryPanel v-if="receiptOrder && canRecover" :work-order="receiptOrder" :token="token" :run-id="recoveryRun" />
        <p v-if="loading" class="muted" role="status">正在恢复对话…</p>
        <article v-for="shown in turns" :key="shown.id" :id="'turn-'+shown.id" class="factory-turn">
          <div class="factory-question"><small>你</small><p>{{shown.question}}</p></div>
          <section class="factory-response" aria-label="Agent 回复" :aria-live="shown.id===latest?.id ? 'polite' : 'off'"
            :aria-busy="isActive(shown)">
            <h2>工厂运营 Agent</h2>
            <p v-if="isActive(shown)" class="muted" role="status">我正在核对相关记录，请稍等。</p>
            <p v-if="shown.loadError" class="notice">{{shown.loadError}}
              <button type="button" class="quiet" @click="loadTurn(shown)">重新读取</button>
            </p>
            <p v-if="shown.status==='INTERRUPTED'" class="notice">这次查询中断了。你可以展开已查到的资料，或重新发送问题。</p>
            <p v-if="shown.result?.scopeChanged" class="notice">部分资料的查看范围已变化，以下只显示你现在有权查看的结果。</p>
            <div v-for="(item,index) in paragraphs(shown)" :key="index" class="factory-paragraph">
              <span v-if="item.kind==='inference'" class="factory-kind">推断</span>
              <div class="factory-markdown" v-html="markdown.render(item.text)"></div>
              <div v-if="item.refs?.length" class="factory-citations">
                <button v-for="id in item.refs" :key="id" class="evidence-link" type="button"
                  :aria-label="'查看依据 '+id" @click="reveal(shown.id,id)">[{{id}}]</button>
              </div>
            </div>
            <template v-if="shown.result && shown.id===latest?.id">
            <ul v-if="shown.result.candidates?.length" class="factory-candidates">
              <li v-for="item in shown.result.candidates" :key="item.value">
                <button class="secondary" type="button" @click="pick(item)">{{item.label}}</button>
              </li>
            </ul>
            <div v-if="shown.result.focus?.lotId" class="factory-actions">
              <button class="secondary" type="button" @click="followLot">追查该批次还影响谁</button>
              <RouterLink v-if="canCompare && shown.result.handoffs?.some(item=>item.type==='reallocation')" class="nav-link"
                :to="'/agent-tasks?intent=COMPARE&lotId='+shown.result.focus.lotId">打开换批策略试算</RouterLink>
            </div>
            <div v-if="shown.result.focus?.page" class="factory-actions">
              <button type="button" class="secondary" :disabled="busy || active || !!pending" @click="askNextPage">查看下一页</button>
            </div>
            <div v-if="canRecover && recoveryOrder && !receiptOrder" class="factory-actions">
              <button type="button" class="secondary" :aria-expanded="recoveryOpen" @click="recoveryOpen=!recoveryOpen">{{recoveryOpen?'收起交付试算':'打开交付试算'}}</button>
            </div>
            <FactoryRecoveryPanel v-if="recoveryOpen && canRecover && recoveryOrder && !receiptOrder"
              :key="shown.id" :work-order="recoveryOrder" :token="token" />
            </template>
          </section>
          <details v-if="shown.evidence?.length || shown.result?.missing?.length || shown.result?.steps?.length"
            class="factory-evidence">
            <summary>查看依据与查询过程</summary>
            <p v-for="text in shown.result?.missing" :key="text" class="notice">{{text}}</p>
            <details v-for="item in shown.evidence" :key="item.id" :id="'factory-'+shown.id+'-'+item.id">
              <summary tabindex="-1"><strong>{{item.id}} · {{tools[item.tool] || item.tool}}</strong>
                <small>{{evidenceStates[item.status]}} · {{formatDate(item.readAt)}}</small>
              </summary>
              <div v-if="item.status==='ok'">
                <p v-if="item.data?.truncated" class="muted">明细已截取。当前列表不能代表全部记录。</p>
                <div v-if="item.tool==='knowledge'">
                  <blockquote v-for="row in item.data.records" :key="row.citationId">
                    <strong>{{row.code}} · {{row.title}} · {{row.label}}</strong>
                    <p>{{row.content}}</p>
                  </blockquote>
                </div>
                <FactoryMetricEvidence v-else-if="item.tool==='analytics'" :data="item.data" @inspect="inspectMetricOrder" />
                <pre v-else>{{display(item.data)}}</pre>
                <div class="factory-links">
                  <RouterLink v-if="item.tool==='lot'" :to="'/supply?lot='+item.data.id">查看批次详情</RouterLink>
                  <RouterLink v-for="row in linkedLots(item)" :key="row.lotId" :to="'/supply?lot='+row.lotId">查看 {{row.supplierLot}}</RouterLink>
                  <RouterLink v-for="row in linkedCommands(item)" :key="row.id" :to="'/exceptions?command='+row.id">查看提交 {{row.reportNo || row.id.slice(0,8)}}</RouterLink>
                  <a v-if="courseLinks[item.tool]" :href="'http://127.0.0.1:5174'+courseLinks[item.tool]" target="_blank" rel="noopener">打开课程业务页</a>
                </div>
              </div>
            </details>
            <details v-if="shown.result?.steps?.length && !shown.result.scopeChanged" class="factory-trace">
              <summary>调查路径</summary>
              <ol>
                <li v-for="(step,index) in shown.result.steps" :key="index">{{step.reason}} · {{tools[step.tool]}} · {{evidenceStates[step.status]}} <span v-if="step.ref">[{{step.ref}}]</span></li>
              </ol>
              <p class="muted">{{shown.result.mode==='model'?'模型参与规划':'规则规划'}} · {{shown.result.metrics.toolCalls}} 次工具查询 · {{(shown.result.metrics.elapsedMs/1000).toFixed(1)}} 秒</p>
            </details>
          </details>
        </article>
        <form class="factory-compose" @submit.prevent="ask()">
          <p v-if="contextLabel" class="factory-context">{{contextLabel}} <button type="button" class="quiet" @click="clearContext">移除对象</button></p>
          <label for="factory-message">业务问题</label>
          <textarea id="factory-message" v-model.trim="draft" rows="3" maxlength="1000"
            :placeholder="latest ? '继续追问，或提出新问题' : '例如：这张工单报了工，为什么进度没更新？'"></textarea>
          <p v-if="notice" class="notice" role="alert">{{notice}}</p>
          <button v-if="pending" class="secondary" type="button" :disabled="busy" @click="submitPending">找回提交结果</button>
          <button class="primary" type="submit" :disabled="loading || busy || active || !!pending || !draft">发送问题</button>
        </form>
      </section>
    </div>
  </div>
</template>

<script setup>
import {computed,nextTick,onBeforeUnmount,onMounted,ref} from 'vue'
import {useRoute} from 'vue-router'
import MarkdownIt from 'markdown-it'
import {call} from './api.js'
import {useModuleSession} from './session.js'
import FactoryMetricEvidence from './FactoryMetricEvidence.vue'
import FactoryRecoveryPanel from './FactoryRecoveryPanel.vue'

const route=useRoute(),{user,token}=useModuleSession()
const history=ref([]), turns=ref([]), draft=ref(''), notice=ref(''), busy=ref(false), pending=ref(null), loading=ref(true)
const markdown=new MarkdownIt({html:false,linkify:false,breaks:true}).disable(['image','link','autolink'])
const latest=computed(()=>turns.value.at(-1))
const key='aero-factory-'+user.value.userId
const current=ref(sessionStorage.getItem(key)||crypto.randomUUID())
const orderPattern=/^[A-Za-z0-9_-]{1,60}$/, uuidPattern=/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i
const routeAnchor={
  ...(typeof route.query.wo==='string'&&orderPattern.test(route.query.wo)?{workOrder:route.query.wo}:{}),
  ...(typeof route.query.lot==='string'&&uuidPattern.test(route.query.lot)?{lotId:route.query.lot}:{}),
}
const routeAnchorKey=key+'-anchor'
const routeAnchorMarker=()=>JSON.stringify([current.value,routeAnchor])
const anchor=ref(sessionStorage.getItem(routeAnchorKey)===routeAnchorMarker() ? {} : {...routeAnchor})
const contextLabel=computed(()=>anchor.value.workOrder ? '当前工单 '+anchor.value.workOrder : anchor.value.lotId ? '当前批次 '+anchor.value.lotId : '')
const canCompare=computed(()=>user.value.roles.some(role=>['ADMIN','TEAM_LEADER','PLANNER'].includes(role)))
const canRecover=computed(()=>user.value.roles.some(role=>['ADMIN','TEAM_LEADER','SUPERVISOR'].includes(role)))
const recoveryRun=typeof route.query.recoveryRun==='string' && uuidPattern.test(route.query.recoveryRun) ? route.query.recoveryRun : ''
const receiptOrder=recoveryRun && typeof route.query.wo==='string' && orderPattern.test(route.query.wo) ? route.query.wo : ''
const recoveryOrder=computed(()=>latest.value?.result?.handoffs?.find(item=>item.type==='recovery')?.id)
const recoveryOpen=ref(false)
const isActive=turn=>['QUEUED','RUNNING'].includes(turn?.status)
const active=computed(()=>isActive(latest.value))
function paragraphs(turn){
  const result=turn.result
  if(!result)return []
  if(result.answer?.paragraphs?.length)return result.answer.paragraphs
  if(result.candidates?.length)return [{text:'我找到了几条可能对应的记录。你想查哪一条？',refs:[]}]
  if(result.findings?.length)return result.findings
  if(result.scopeChanged)return []
  return [{text:result.missing?.[0] || '我没有找到足够的资料。你可以补充工单号、批次或要查的时间。',refs:[]}]
}
const examples=computed(()=>user.value.roles.includes('OPERATOR')
  ? ['我的工单报工有没有入账？','我的工时记录同步了吗？']
  : ['193 工单今天能交吗？报了工为什么看板没更新？','哪些工单争用同一批库存？',
     '本月和上月的准时交付率按车间对比','近三个月按月份和设备统计工序报工量'])
const tools={order:'工单计划',operations:'工序实绩',progress:'工序进度投影',reports:'原始报工回执',terminal:'终端异常台账',feeding:'课程领料账',
  supply_risk:'扩展供料风险',order_lots:'工单批次追溯',lot:'扩展批次及已发去向',labor:'工时记录',assignments:'派工记录',inspection:'检验记录',
  resource:'资源占用冲突',part:'零件档案',bom:'当前 BOM',route:'工艺路线',snapshot:'工单下达快照',otd:'准时交付率',quality:'质量统计',exports:'报表记录',
  alerts:'延期预警',portfolio:'共享库存风险',knowledge:'现行规程',find_order:'匹配工单',find_lot:'匹配批次',analytics:'经营指标分析',
  lot_impact:'批次关联工单与开工汇总',sync_check:'指定工序同步核对'}
const courseLinks={order:'/order/work-order',snapshot:'/order/work-order',part:'/order/part',bom:'/order/part',route:'/process/route',feeding:'/material/issue',
  operations:'/process/flow',reports:'/process/flow',progress:'/board/progress',inspection:'/process/flow',resource:'/process/occupancy',
  assignments:'/labor/dispatch',labor:'/labor/dispatch',otd:'/board/quality',quality:'/board/quality',exports:'/board/report',alerts:'/board/alert'}
const states={QUEUED:'等待调查',RUNNING:'正在调查',COMPLETED:'调查结束',INTERRUPTED:'调查中断'}
const evidenceStates={ok:'已读取',missing:'未找到',restricted:'范围受限',unavailable:'服务暂未返回'}
const fields={woNo:'工单号',opSeq:'工序序号',reportNo:'报工号',status:'状态',doneQty:'已完成',planQty:'计划量',planEndDate:'计划完工日',receivedAt:'到货时间',
  supplierLot:'供应商批号',warehouseCode:'仓库',materialCode:'物料编码',inventoryAuthority:'库存账',quantity:'数量',issuedQty:'已发量',
  remainingQty:'剩余量',uncoveredQty:'未覆盖',poolGapQty:'共享库存缺口',blockedQty:'受阻量',inboundQty:'待到货量',unit:'单位',records:'明细',
  reservations:'预留',issues:'实际发料',balances:'库存余量',ruleVersion:'规则版本',revision:'源版本',version:'源版本',truncated:'已截取',asOf:'数据时间'}
const translate=value=>Array.isArray(value)?value.map(translate):value&&typeof value==='object'
  ?Object.fromEntries(Object.entries(value).map(([k,v])=>[fields[k]||k,translate(v)])):value
const display=value=>JSON.stringify(translate(value),null,2)
const formatDate=value=>value?new Date(value).toLocaleString('zh-CN',{hour12:false}):'—'
const linkedLots=item=>item.tool==='order_lots'
  ?Array.from(new Map(item.data.records.filter(row=>row.lotId).map(row=>[row.lotId,row])).values()).slice(0,6):[]
const linkedCommands=item=>item.tool==='terminal'?item.data.records.slice(0,5):[]
const api=(suffix='',method='GET',body)=>call('/ext/factory-inquiries'+suffix,token.value,method,body)
let live=true, pollTimer, revision=0, sending=false

function scrollToTurn(id) {
  document.getElementById('turn-'+id)?.scrollIntoView({block:'start',behavior:'smooth'})
}
function reveal(turnId,id) {
  const detail=document.getElementById('factory-'+turnId+'-'+id)
  if(!detail)return
  detail.closest('.factory-evidence').open=true
  detail.open=true
  detail.querySelector('summary')?.focus({preventScroll:true})
  detail.scrollIntoView({block:'nearest'})
}
async function refresh(){
  const conversation=current.value
  const items=await api('?conversationId='+conversation)
  if(live&&conversation===current.value)history.value=items
}
function saveTurn(turn) {
  const index=turns.value.findIndex(item=>item.id===turn.id)
  if(index===-1) turns.value.push(turn)
  else turns.value[index]=turn
}
async function loadTurn(turn, generation=revision) {
  if (!live || generation!==revision) return
  try {
    const response=await api('/'+turn.id)
    if(!live||generation!==revision)return
    saveTurn(response)
    if(isActive(response)) {
      clearTimeout(pollTimer)
      pollTimer=setTimeout(()=>loadTurn(response,generation),1200)
    } else {
      const entry=history.value.find(item=>item.id===response.id)
      if(entry)entry.status=response.status
    }
  } catch(error) {
    if(!live||generation!==revision)return
    saveTurn({...turn,loadError:error.message})
    if(isActive(turn) && error.uncertain) {
      clearTimeout(pollTimer)
      pollTimer=setTimeout(()=>loadTurn(turn,generation),3500)
    }
  }
}
function clearContext(){
  if(routeAnchor.workOrder||routeAnchor.lotId)sessionStorage.setItem(routeAnchorKey,routeAnchorMarker())
  anchor.value={}
}
function reset(){
  if(loading.value||active.value||busy.value)return
  ++revision
  clearTimeout(pollTimer)
  current.value=crypto.randomUUID()
  sessionStorage.setItem(key,current.value)
  sessionStorage.removeItem(key+'-pending')
  pending.value=null;history.value=[];turns.value=[];draft.value='';notice.value='';recoveryOpen.value=false
  clearContext()
}
async function ask(override=null) {
  if(loading.value||!draft.value||active.value||pending.value||busy.value)return
  const body={requestId:crypto.randomUUID(),conversationId:current.value,question:draft.value,...(override||anchor.value)}
  sessionStorage.setItem(key,current.value)
  pending.value=body
  sessionStorage.setItem(key+'-pending',JSON.stringify(body))
  await submitPending()
}
async function submitPending(){
  if(!pending.value||sending)return
  sending=true
  busy.value=true
  notice.value=''
  try{
    const response=await api('','POST',pending.value)
    if(!live)return
    draft.value=''
    pending.value=null
    sessionStorage.removeItem(key+'-pending')
    clearContext()
    recoveryOpen.value=false
    saveTurn(response)
    if(!history.value.some(item=>item.id===response.id))
      history.value.unshift({id:response.id,question:response.question,status:response.status})
    await nextTick()
    scrollToTurn(response.id)
    if(isActive(response)) await loadTurn(response)
  }catch(error){
    if(!live)return
    notice.value=error.message
    if(!error.uncertain){pending.value=null; sessionStorage.removeItem(key+'-pending')}
  }finally{sending=false;busy.value=false}
}
function pick(item){
  draft.value=latest.value.question
  return ask(item.type==='order'?{workOrder:item.value}:{lotId:item.value})
}
function followLot(){
  anchor.value={lotId:latest.value.result.focus.lotId}
  draft.value='刚才的批次还影响哪些工单？区分已经发料和未发预留。'
}
function askNextPage(){
  anchor.value={}
  draft.value='下一页'
  return ask()
}
function inspectMetricOrder(workOrder, metric){
  anchor.value={workOrder}
  draft.value=metric==='reported_qty'?'核对这张工单的原始报工和工序进度。'
    : ['pass_rate','first_pass_rate'].includes(metric)?'核对这张工单的检验和复检记录。'
    : '核对这张工单的交付风险、报工进度和供料情况。'
}
onMounted(async()=>{
  try{
    pending.value=JSON.parse(sessionStorage.getItem(key+'-pending')||'null')
    await refresh()
    if(!live)return
    const saved=[...history.value].reverse()
    turns.value=[...saved]
    const generation=revision
    if(saved.length) {
      await loadTurn(saved.at(-1),generation)
      if(!live || generation!==revision)return
      loading.value=false
      await nextTick()
      scrollToTurn(latest.value.id)
      for(let end=saved.length-1; end>0 && live && generation===revision; end-=4)
        await Promise.all(saved.slice(Math.max(0,end-4),end).map(turn=>loadTurn(turn,generation)))
    }
  }catch(error){if(live)notice.value=error.message}
  finally{loading.value=false}
})
onBeforeUnmount(()=>{live=false;clearTimeout(pollTimer)})
</script>

<style scoped>
.factory-shell{max-width:1280px;margin:0 auto}
.factory-title{display:flex;justify-content:space-between;align-items:center;gap:1rem;margin-bottom:1rem}
.factory-title h1{margin:.25rem 0}
.factory-layout{display:grid;grid-template-columns:minmax(0,245px) minmax(0,1fr);gap:1rem;align-items:start}
.factory-history h2,.factory-examples h2{font-size:1.15rem;margin:0 0 .7rem}
.factory-history button{display:flex;flex-direction:column;width:100%;text-align:left;align-items:start;padding:.6rem;margin-bottom:.3rem;white-space:normal}
.history-item span{width:100%;overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
.history-item small{color:#52667d}
.history-item.selected{background:#e7eef7;border-color:#718ca9}
.factory-examples,.factory-actions,.factory-links{display:flex;flex-wrap:wrap;gap:.55rem}
.factory-examples h2{flex-basis:100%}
.factory-examples button{white-space:normal;text-align:left}
.factory-question{background:#edf3fa;margin:0 0 1rem auto;max-width:85%;width:fit-content;padding:.7rem .9rem;border-radius:.65rem .65rem .2rem .65rem;overflow-wrap:anywhere}
.factory-question small{display:block;color:#52667d;text-align:right}
.factory-question p{margin:.15rem 0 0;white-space:pre-wrap}
.factory-turn{scroll-margin-top:1rem}
.factory-turn+.factory-turn{margin-top:1.5rem;padding-top:1rem;border-top:1px solid #dce5ed}
.factory-response{padding:.2rem 0;overflow-wrap:anywhere}
.factory-response h2{font-size:.92rem;margin:.25rem 0 .55rem;color:#465b72}
.factory-paragraph{margin:.55rem 0;line-height:1.7}
.factory-markdown{overflow-x:auto}
.factory-markdown :deep(p){margin:.35rem 0}
.factory-markdown :deep(ul),.factory-markdown :deep(ol){margin:.35rem 0;padding-left:1.45rem}
.factory-markdown :deep(table){border-collapse:collapse;font-size:.92rem}
.factory-markdown :deep(th),.factory-markdown :deep(td){border:1px solid #dce5ed;padding:.35rem .65rem;text-align:left}
.factory-markdown :deep(th){background:#edf3fa}
.factory-markdown :deep(pre){overflow:auto;background:#f6f8fb;padding:.6rem}
.factory-citations{display:flex;flex-wrap:wrap}
.factory-kind{color:#775315;font-size:.83rem;padding-right:.35rem}
.factory-candidates{list-style:none;padding:0;display:flex;flex-wrap:wrap;gap:.5rem}
.factory-evidence{margin-top:1rem}
details{border:1px solid #dce5ed;border-radius:.5rem;margin:.55rem 0;padding:.65rem .8rem}
summary{cursor:pointer;overflow-wrap:anywhere}
summary small{margin-left:.55rem;color:#52667d}
pre{background:#f6f8fb;border-radius:.4rem;padding:.7rem;white-space:pre-wrap;word-break:break-word;max-height:300px;overflow:auto}
blockquote{border-left:3px solid #9cb4cf;padding-left:.8rem;margin-left:0}
.evidence-link{border:0;background:none;color:#134c87;padding:0 .25rem;cursor:pointer}
.evidence-link:hover{text-decoration:underline}
.factory-compose{margin-top:1rem;border-top:1px solid #dce5ed;padding-top:1rem}
.factory-compose textarea{width:100%;resize:vertical;box-sizing:border-box}
.factory-context{overflow-wrap:anywhere}
@media (max-width:700px){
  .factory-layout{grid-template-columns:minmax(0,1fr)}
  .factory-history{max-height:200px;overflow:auto}
  .factory-title h1{font-size:1.35rem}
}
</style>
