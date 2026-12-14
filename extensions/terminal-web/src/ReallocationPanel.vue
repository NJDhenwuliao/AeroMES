<template>
 <section class="analysis-panel reallocation" aria-label="原子换批">
  <div class="panel-heading"><h3>未发数量换批</h3><span class="badge">原预留与新预留一起提交</span></div>
  <p class="hint">仅处理正式预留中全部尚未发出的数量。同物料、同仓库，优先保留原合格占用，再按有效期选择替代批次；已发料来源保持不变。</p>
  <p v-for="link in reservation.replacements" :key="link.id" class="notice">{{link.sourceReservationId===reservation.id?'本预留的剩余数量已由新预留承接。':'本预留承接自历史预留。'}}<button class="secondary" @click="$emit('open-reservation',link.sourceReservationId===reservation.id?link.targetReservationId:link.sourceReservationId)">查看{{link.sourceReservationId===reservation.id?'承接':'原'}}预留</button></p>
  <div class="center-actions"><button v-if="writer && reservation.status==='COMMITTED'" class="secondary" @click="preview" :disabled="busy || disabled || !!pending">生成换批试算</button><button class="quiet" @click="refresh" :disabled="busy">刷新换批方案</button><select v-if="history.length" aria-label="换批方案历史" v-model="selected" @change="choose" :disabled="busy || !!pending"><option value="">最近10次试算</option><option v-for="p in history" :key="p.id" :value="p.id">{{time(p.createdAt)}} · {{label(p.status)}}</option></select></div>
  <p v-if="pending" class="notice"><b>{{pending.action==='preview'?'试算登记':pending.action==='apply'?'换批执行':'放弃方案'}}结果待核对</b> · 已保存原请求，暂停本页其它库存操作。<button class="secondary" @click="retry" :disabled="busy">原请求重试 / 核对换批</button></p>
  <p v-if="message" class="notice" role="status">{{message}}</p>
  <template v-if="proposal">
   <h4>方案 {{proposal.id.slice(0,8)}} · {{label(proposal.effectiveStatus)}}</h4>
   <p class="hint">工单 {{proposal.sourceSnapshot.woNo}} · {{proposal.materialCode}} / {{proposal.warehouseCode}} · 有效至 {{time(proposal.expiresAt)}} · 规则 {{proposal.ruleVersion}}</p>
   <p class="notice">本次承接未发 {{proposal.quantity}} {{proposal.sourceSnapshot.unit}}。试算未提前占用目标库存；执行前会核对当前预留、库存和批次。实物数量不因换批增加或减少。</p>
   <p v-if="proposal.blockReason" class="notice">{{proposal.blockReason}}<span v-if="proposal.blockCode==='STOCK_SHORTAGE'"> · 缺口 {{proposal.shortageQty}} {{proposal.sourceSnapshot.unit}}</span></p>
   <p v-if="['STALE','EXPIRED'].includes(proposal.effectiveStatus)" class="notice">原预留或目标已变化，或试算超过2分钟。不能执行本方案，请重新试算；原占用保留。</p>
   <div class="supply-table-wrap"><table class="supply-table"><thead><tr><th>目标批次</th><th>分配数量</th><th>保留原占用</th><th>选择原因</th></tr></thead><tbody><tr v-for="line in proposal.lines" :key="line.id"><td>{{line.supplierLot}}<small>{{line.location}} · 有效期 {{line.expiresOn || '未设置'}}</small></td><td>{{line.quantity}}</td><td>{{line.keptQty}}</td><td>{{line.selectionReason}}</td></tr></tbody></table></div>
   <template v-if="writer && proposal.effectiveStatus==='READY'">
    <label>换批原因<textarea v-model="reason" maxlength="500" placeholder="说明冻结/过期影响及本次调整依据" :disabled="busy || !!pending"></textarea></label>
    <label class="supply-check"><input type="checkbox" v-model="confirmed" :disabled="busy || !!pending">我已核对目标批次和未发数量，确认按此方案整体换批</label>
    <button class="primary" @click="apply" :disabled="busy || disabled || !!pending || !reason.trim() || !confirmed">确认执行原子换批</button>
   </template>
   <button v-if="writer && ['READY','BLOCKED','STALE','EXPIRED'].includes(proposal.effectiveStatus)" class="quiet" @click="cancel" :disabled="busy || disabled || !!pending">放弃本方案</button>
   <p v-for="link in proposal.replacement" :key="link.id" class="notice">已整体提交，承接预留 {{link.targetReservationId.slice(0,8)}}。<button class="secondary" @click="$emit('open-reservation',link.targetReservationId)">查看承接预留</button></p>
   <details v-if="proposal.sourceLotIds?.length"><summary>让诊断助手解读本方案</summary><p class="hint">模型只能解释固定方案和证据，不能执行换批。2分钟方案有效期不会因分析延长。</p><SupplyAnalysisPanel :key="proposal.id" :lot-id="proposal.sourceLotIds[0]" :proposal-id="proposal.id" :token="token" :user="user" /></details>
  </template>
 </section>
</template>
<script setup>
import {computed,onMounted,onBeforeUnmount,ref} from 'vue'
import {call} from './api.js'
import SupplyAnalysisPanel from './SupplyAnalysisPanel.vue'
const props=defineProps({reservation:Object,token:String,user:Object,disabled:Boolean})
const emit=defineEmits(['changed','pending','open-reservation'])
const busy=ref(false),history=ref([]),proposal=ref(null),selected=ref(''),reason=ref(''),confirmed=ref(false),message=ref(''),pending=ref(null)
const writer=computed(()=>props.user.roles.some(x=>['ADMIN','PLANNER','TEAM_LEADER'].includes(x)))
const key='aero-reallocation-'+props.user.userId+'-'+props.reservation.id
try{pending.value=JSON.parse(sessionStorage.getItem(key))}catch{}
let alive=true
const time=x=>x?new Date(x).toLocaleString('zh-CN',{hour12:false}):'—'
const label=x=>({READY:'待人工确认',BLOCKED:'条件不足',APPLIED:'已换批',STALE:'依据已变化',EXPIRED:'已过期',CANCELLED:'已放弃'}[x]||x)
const api=(p,m='GET',b)=>call('/supply-api'+p,props.token,m,b)
async function choose(){if(!selected.value)return;busy.value=true;try{proposal.value=await api('/reallocation-proposals/'+selected.value);confirmed.value=false}catch(e){message.value=e.message;proposal.value=null}finally{busy.value=false}}
async function refresh(){busy.value=true;try{history.value=await api('/reservations/'+props.reservation.id+'/reallocation-proposals');if(!selected.value&&history.value.length)selected.value=history.value[0].id;if(selected.value)proposal.value=await api('/reallocation-proposals/'+selected.value);confirmed.value=false}catch(e){message.value=e.message;proposal.value=null}finally{busy.value=false}}
function persist(p){if(p)sessionStorage.setItem(key,JSON.stringify(p));else sessionStorage.removeItem(key);pending.value=p;emit('pending',!!p)}
async function start(action,path,body){try{persist({action,path,body:{...body,requestId:crypto.randomUUID()}})}catch{message.value='浏览器无法保存原请求，尚未提交，请检查存储。';return}await retry()}
async function preview(){await start('preview','/reservations/'+props.reservation.id+'/reallocation-proposals',{version:props.reservation.version})}
async function apply(){if(!confirmed.value)return;await start('apply','/reallocation-proposals/'+proposal.value.id+'/apply',{version:proposal.value.version,planHash:proposal.value.planHash,reason:reason.value.trim()})}
async function cancel(){const text=window.prompt('请填写放弃方案原因，原库存预留不变');if(text?.trim())await start('cancel','/reallocation-proposals/'+proposal.value.id+'/cancel',{version:proposal.value.version,reason:text.trim()})}
async function retry(){
 if(!pending.value)return;busy.value=true;const p=pending.value;
 try{
  const result=await api(p.path,'POST',p.body);if(!alive)return;persist(null);
  selected.value=p.action==='apply'?result.proposalId:result.id;proposal.value=await api('/reallocation-proposals/'+selected.value);history.value=await api('/reservations/'+props.reservation.id+'/reallocation-proposals');confirmed.value=false;
  message.value=p.action==='apply'?'换批已整体提交，已发料保持原来源。':p.action==='preview'?'试算已保存，请核对后确认；目标库存尚未占用。':'方案已放弃，原预留不变。';
  if(p.action==='apply')emit('changed')
 }catch(e){if(!alive)return;message.value=e.message;if(!e.uncertain&&e.code!=='AUTH'){persist(null);if(selected.value)try{proposal.value=await api('/reallocation-proposals/'+selected.value)}catch{}}}finally{busy.value=false}
}
onMounted(()=>{emit('pending',!!pending.value);refresh()})
onBeforeUnmount(()=>{alive=false;emit('pending',false)})
</script>
<style scoped>
.reallocation{min-width:0;overflow-wrap:anywhere}.reallocation textarea{width:100%;padding:10px;font:inherit;border:1px solid var(--line);border-radius:6px}.reallocation .center-actions{flex-wrap:wrap}.reallocation select{max-width:100%;min-width:0}.reallocation details{margin-top:18px}.reallocation table{font-size:12px}
@media(max-width:640px){.reallocation{padding:12px}.reallocation .panel-heading{flex-wrap:wrap}.reallocation .badge{white-space:normal}}
</style>
