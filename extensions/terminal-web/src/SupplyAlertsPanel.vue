<template>
 <section class="panel">
  <div class="panel-heading"><h2>供料异常</h2><button class="secondary" @click="load(false)" :disabled="loading">刷新供料异常</button></div>
  <p class="hint">当前账号的仓库权限由供料服务实时核对。此处展示异步同步的质量冻结状态；处置时以批次详情的最新状态为准。</p>
  <label>源状态<select aria-label="源状态" v-model="state" @change="load(false)" :disabled="loading"><option value="">全部</option><option value="OPEN">冻结待跟进</option><option value="RELEASED">已解冻</option></select></label>
  <p v-if="error" class="notice" role="alert">{{error}}</p>
  <p v-if="!enabled" class="notice">供料消息同步尚未启用，请到供料中心核对最新情况。</p>
  <p v-else-if="connection!=='CONNECTED'" class="notice">消息连接暂不可用，以下为已保存的历史投影。请到供料中心确认最新状态。</p>
  <p class="hint">读取时间 {{time(asOf)}} · 手动刷新更新列表。同步时间不代表源状态此刻仍未变化。</p>
  <div class="supply-table-wrap alerts-desktop"><table class="supply-table"><thead><tr><th>物料 / 批次</th><th>仓库 / 源版本</th><th>源状态 / 原因</th><th>事件发生 / 同步时间</th><th>处置入口</th></tr></thead><tbody>
   <tr v-for="row in rows" :key="row.alertId"><td><b>{{row.materialCode}}</b><small>{{row.supplierLot}}</small></td><td>{{row.warehouseCode}}<small>版本 {{row.sourceVersion}}</small></td><td><span class="badge">{{row.sourceStatus==='OPEN'?'冻结待跟进':'已解冻'}}</span><p>{{row.reason}}</p></td><td>{{time(row.sourceOccurredAt)}}<small>{{time(row.projectedAt)}}</small></td><td><RouterLink class="nav-link" :to="'/supply?lot='+encodeURIComponent(row.lotId)">查看批次与影响工单</RouterLink><button class="secondary" @click="selectLot(row.lotId)">分析批次影响</button></td></tr>
  </tbody></table></div>
  <div class="alerts-mobile"><article v-for="row in rows" :key="row.alertId" class="alert-card"><div class="panel-heading"><b>{{row.materialCode}}</b><span class="badge">{{row.sourceStatus==='OPEN'?'冻结待跟进':'已解冻'}}</span></div><p>{{row.supplierLot}}</p><p class="hint">{{row.warehouseCode}} · 源版本 {{row.sourceVersion}}</p><p>{{row.reason}}</p><p class="hint">事件发生 {{time(row.sourceOccurredAt)}}<br>同步时间 {{time(row.projectedAt)}}</p><RouterLink class="nav-link" :to="'/supply?lot='+encodeURIComponent(row.lotId)">查看批次与影响工单 →</RouterLink><button class="secondary" @click="selectLot(row.lotId)">分析批次影响</button></article></div>
  <p v-if="!rows.length" class="empty">{{loading?'正在核对仓库权限并读取…':error?'读取失败，刷新后重试':'暂无可见的供料异常'}}</p>
  <button v-if="cursor" class="secondary" @click="load(true)" :disabled="loading">加载更多</button>
  <template v-if="selectedLot"><div class="panel-heading"><h3>本批次跟进</h3><button class="quiet" @click="selectedLot=null">关闭批次分析</button></div><p class="hint">质量冻结状态独立保留，下列换批只是已提交的供料承接记录，以源预留最新状态为准。</p><article v-for="item in replacements" :key="item.id" class="timeline"><b>{{item.woNo}} · 已承接 {{item.quantity}} {{item.unit}}</b><p><RouterLink :to="'/supply?reservation='+item.targetReservationId">查看承接预留</RouterLink> · 原预留 {{item.sourceReservationId.slice(0,8)}}</p></article><SupplyAnalysisPanel :key="selectedLot" :lot-id="selectedLot" :token="token" :user="user" /></template>
 </section>
</template>
<script setup>
import {ref,onMounted,nextTick} from 'vue'
import {call} from './api.js'
import SupplyAnalysisPanel from './SupplyAnalysisPanel.vue'
const props=defineProps({token:String,user:Object})
const selectedLot=ref(null)
const replacements=ref([])
async function selectLot(id){selectedLot.value=id;replacements.value=[];try{const data=await call('/ext/reservation-replacements?lotId='+id,props.token);if(selectedLot.value===id)replacements.value=data}catch(e){error.value=e.message}await nextTick();document.querySelector('.supply-analysis')?.scrollIntoView({behavior:'smooth',block:'start'})}
const state=ref('OPEN'),rows=ref([]),cursor=ref(null),loading=ref(false),error=ref(''),enabled=ref(true),connection=ref(''),asOf=ref(null)
const time=x=>x?new Date(x).toLocaleString('zh-CN',{hour12:false}):'—'
let generation=0
async function load(more=false){const current=++generation;loading.value=true;error.value='';try{const data=await call('/ext/supply-alerts?limit=30'+(state.value?'&state='+state.value:'')+(more&&cursor.value?'&cursor='+encodeURIComponent(cursor.value):''),props.token);if(current!==generation)return;rows.value=more?[...rows.value,...data.records]:data.records;cursor.value=data.nextCursor;enabled.value=data.messagingEnabled;connection.value=data.connection;asOf.value=data.asOf}catch(e){if(current===generation){error.value=e.message;rows.value=[];cursor.value=null}}finally{if(current===generation)loading.value=false}}
defineExpose({refresh:()=>load(false)})
onMounted(()=>load(false))
</script>
<style scoped>
.alerts-mobile{display:none}
.nav-link{color:var(--accent);text-underline-offset:3px}
@media(max-width:640px){.alerts-desktop{display:none}.alerts-mobile{display:block}.alert-card{padding:18px 0;border-bottom:1px solid var(--line);font-size:13px;overflow-wrap:anywhere}.alert-card .panel-heading{align-items:flex-start;margin-bottom:12px}.alert-card .panel-heading b{min-width:0}.alert-card p{margin-bottom:8px}.alert-card a{display:inline-block;margin-top:7px}.alert-card .hint{font-size:11px}}
</style>
