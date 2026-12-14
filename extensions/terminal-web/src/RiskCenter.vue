<template>
  <div class="shell risk-shell">
    <div class="module-content">
        <div class="intro">
          <div><p class="eyebrow">SUPPLY ASSURANCE / INBOX</p><h1>供料风险待办</h1>
            <p class="muted">收到质量冻结事件后登记待办。发起调查或比较后，Agent 才开始工作。</p>
          </div>
          <button class="secondary" :disabled="loading || busy" @click="load()">刷新待办</button>
        </div>
        <p v-if="notice" class="notice" role="alert">{{ notice }}</p>
        <div v-if="pending" class="notice">
          <b>任务发起结果待核对</b> · 沿用当前浏览器保存的原请求。
          <button class="secondary" :disabled="busy || loading" @click="send">核对原请求</button>
        </div>
        <nav class="supply-tabs" aria-label="待办筛选">
          <button v-for="tab in tabs" :key="tab.key" :class="state===tab.key?'primary':'secondary'"
                  :aria-pressed="state===tab.key" :disabled="loading || busy" @click="switchState(tab.key)">{{ tab.label }}</button>
        </nav>
        <p class="hint">待办状态随消息更新。调查完成和换批完成均不会解除质量冻结。</p>
        <p v-if="!records.length" class="panel empty" role="status">{{ loading ? '正在读取…' : failed ? '待办暂不可用，请刷新。' : state==='OPEN' ? '当前授权仓库暂无待跟进的冻结。' : '当前授权仓库暂无关闭记录。' }}</p>
        <section class="risk-grid" aria-label="供料风险记录">
          <article v-for="risk in records" :key="risk.id" class="panel risk-card">
            <div class="panel-heading"><h2>{{ risk.supplierLot }}</h2><span class="badge">{{ labels[risk.status] }}</span></div>
            <p class="muted">{{ risk.materialCode }} · {{ risk.warehouseCode }} · {{ risk.workshop }}</p>
            <p class="risk-reason">{{ risk.reason }}</p>
            <p class="hint">冻结 {{ time(risk.openedAt) }} · 来源版本 {{ risk.openedVersion }}</p>
            <p v-if="risk.closedAt" class="hint">关闭 {{ time(risk.closedAt) }} · 来源版本 {{ risk.closedVersion }}</p>
            <div class="risk-actions">
              <RouterLink class="risk-link" :to="'/supply?lot='+risk.lotId">查看源批次</RouterLink>
              <template v-for="intent in intents" :key="intent.key">
                <RouterLink v-if="task(risk,intent.key)" class="risk-link" :to="'/agent-tasks?run='+task(risk,intent.key).id">查看我的{{ intent.short }}</RouterLink>
                <button v-else-if="risk.status==='OPEN' && (intent.key==='DIAGNOSE' || writer)" class="secondary"
                        :disabled="busy || !!pending || loading" @click="start(risk,intent.key)">{{ intent.label }}</button>
              </template>
            </div>
          </article>
        </section>
        <button v-if="cursor" class="secondary" :disabled="busy || loading" @click="load(true)">加载更多</button>
    </div>
  </div>
</template>

<script setup>
import {useRouter} from 'vue-router'
import {useModuleSession} from './session.js'
import {computed,onMounted,onBeforeUnmount,ref} from 'vue'
import {call} from './api.js'

function stored(key){try{return JSON.parse(sessionStorage.getItem(key))}catch{return null}}
const router=useRouter()
const {user,token}=useModuleSession()
const busy=ref(false),loading=ref(false),failed=ref(false),notice=ref(''),state=ref('OPEN'),records=ref([]),cursor=ref(null),pending=ref(null)
const writer=computed(()=>user.value?.roles.some(role=>['ADMIN','PLANNER','TEAM_LEADER'].includes(role)))
const tabs=[{key:'OPEN',label:'待跟进'},{key:'HISTORY',label:'关闭记录'}]
const intents=[{key:'DIAGNOSE',short:'调查',label:'发起 Agent 调查'},{key:'COMPARE',short:'方案比较',label:'比较换批策略'}]
const labels={OPEN:'冻结中',RELEASED:'源批次已解冻',SUPERSEDED:'已有更新的冻结'}
const task=(risk,intent)=>risk.myRuns?.find(run=>run.intent===intent)
const time=value=>new Date(value).toLocaleString('zh-CN',{hour12:false})
const pendingKey=()=> 'aero-risk-start-'+user.value.userId
let alive=true

function restore(){pending.value=stored(pendingKey())}
function persist(value){
  if(value) sessionStorage.setItem(pendingKey(),JSON.stringify(value))
  else sessionStorage.removeItem(pendingKey())
  pending.value=value
}
async function load(append=false){
  if(loading.value)return
  loading.value=true;failed.value=false;notice.value=''
  try{
    const query=new URLSearchParams({state:state.value})
    if(append && cursor.value)query.set('cursor',cursor.value)
    const page=await call('/ext/supply-risks?'+query,token.value)
    if(!alive)return
    records.value=append?[...records.value,...page.records.filter(r=>!records.value.some(x=>x.id===r.id))]:page.records
    cursor.value=page.nextCursor||null
  }catch(e){if(alive){notice.value=e.message;failed.value=true;records.value=[];cursor.value=null}}
  finally{loading.value=false}
}
async function switchState(value){
  if(value===state.value)return
  state.value=value;records.value=[];cursor.value=null;await load()
}
async function start(risk,intent){
  if(busy.value||pending.value||loading.value)return
  try{persist({id:risk.id,body:{requestId:crypto.randomUUID(),intent}})}
  catch{notice.value='无法保存原请求，尚未提交。请检查浏览器存储。';return}
  await send()
}
async function send(){
  if(!pending.value||busy.value||loading.value)return
  busy.value=true;notice.value=''
  const original=pending.value
  try{
    const run=await call('/ext/supply-risks/'+original.id+'/agent-runs',token.value,'POST',original.body)
    if(!alive)return
    persist(null);await router.push({name:'agent',query:{run:run.id}})
  }catch(e){
    if(!alive)return
    if(!e.uncertain&&e.code!=='AUTH'){
      persist(null)
      if(['RISK_CLOSED','RISK_SOURCE_CHANGED','NOT_FOUND'].includes(e.code))await load()
    }
    notice.value=e.message
  }finally{busy.value=false}
}
onMounted(()=>{if(user.value){restore();load()}})
onBeforeUnmount(()=>{alive=false})
</script>

<style scoped>
.risk-shell .top,.risk-actions,.risk-card .panel-heading{flex-wrap:wrap}
.risk-grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,340px),1fr));gap:16px;margin:16px 0}
.risk-card{min-width:0;overflow-wrap:anywhere}
.risk-card h2{font-size:1.1rem}
.risk-actions{display:flex;align-items:center;gap:10px;margin-top:16px}
.risk-link{color:#075b4f;font-weight:600;text-underline-offset:3px}
.risk-reason{white-space:pre-wrap}
.notice button{margin-left:8px}
.intro>button{flex-shrink:0}
</style>
