<template>
 <section class="panel">
  <div class="panel-heading"><h2>消息诊断</h2><button class="secondary" @click="load" :disabled="busy">刷新诊断</button></div>
  <p class="hint">仅管理员与全厂主管可见。发布确认表示消息已由 RabbitMQ 接收；消费入账和供料源状态需分别核对。重放始终使用原事件与原内容。</p>
  <div class="center-filters"><button :class="side==='supply'?'primary':'secondary'" @click="switchSide('supply')" :disabled="busy">供料服务 · 发布</button><button :class="side==='exceptions'?'primary':'secondary'" @click="switchSide('exceptions')" :disabled="busy">异常服务 · 消费</button><label>状态<select v-model="state" @change="load" :disabled="busy"><option value="">最近消息</option><option v-for="s in states" :key="s" :value="s">{{label(s)}}</option></select></label></div>
  <p v-if="notice" role="alert" class="notice">{{notice}}</p>
  <p class="hint">消息同步 {{summary.enabled?'已启用':'未启用'}} · 连接 {{summary.connection || '待读取'}} · 最近最多50条；可按状态查看积压。待发送与等待重试按退避时间自动执行。</p>
  <div class="status-grid"><div v-for="count in summary.counts" :key="count.state"><small>{{label(count.state)}}</small><strong>{{count.count}}</strong></div></div>
  <p v-if="summary.inbox" class="hint">已消费事件：{{summary.inbox.map(x=>x.outcome+' '+x.count).join(' / ') || '暂无'}}</p>
  <div v-if="pending" class="notice"><b>上次{{pending.action==='archive'?'归档':'重放'}}结果未确认</b><p>原请求 {{pending.body.requestId}} 已保存，请用原请求核对结果。</p><button class="primary" @click="sendPending" :disabled="busy">原请求重试 / 核对</button></div>
  <div class="center-layout">
   <section class="case-list"><p v-if="!summary.records?.length" class="empty">暂无此状态消息</p><button v-for="row in summary.records" :key="row.id" class="case-row" :class="{active:detail?.id===row.id}" @click="open(row.id)" :disabled="busy"><span class="case-title"><b>{{row.eventType || row.eventId?.slice(0,8) || row.id.slice(0,8)}}</b><span class="badge">{{label(row.publishState || row.status)}}</span></span><small>记录 {{row.id.slice(0,8)}} · 总尝试 {{row.attemptCount}} · 本轮 {{row.cycleAttempts}}</small><span>{{row.lastError || '暂无错误'}}</span><small>{{time(row.createdAt)}}</small></button></section>
   <section v-if="detail" class="case-detail">
    <h3>{{label(detail.publishState || detail.status)}} · {{detail.id.slice(0,8)}}</h3><p class="hint">事件 {{detail.eventId || detail.id}} · 版本 {{detail.version}} · 下次自动尝试 {{['PENDING','RETRY'].includes(detail.publishState || detail.status)?time(detail.nextAttemptAt):'无'}}</p>
    <p class="notice">{{detail.lastError || '没有错误记录'}}</p>
    <template v-if="(detail.publishState || detail.status)==='DEAD'"><label>重放 / 归档原因<textarea v-model="reason" maxlength="500" placeholder="先确认根因已修复，再说明本次处理依据"></textarea></label><p class="hint">重放不修改消息内容。协议错误需要修复代码或契约后重放；归档仅表示保留记录后停止处理。</p><button class="primary" @click="act('replay')" :disabled="busy || !!pending || !reason.trim()">重新处理原消息</button><button v-if="side==='exceptions'" class="secondary" @click="act('archive')" :disabled="busy || !!pending || !reason.trim()">归档无效消息</button></template>
    <h3>尝试记录（最近50条）</h3><article v-for="item in detail.attempts" :key="item.sequence" class="timeline"><b>#{{item.sequence}} · {{label(item.outcome)}}</b><p>{{item.error || '—'}}</p><small>{{time(item.startedAt)}} → {{time(item.finishedAt)}}</small></article>
    <h3>人工留痕（最近50条）</h3><article v-for="item in detail.actions" :key="item.requestId" class="timeline"><b>{{item.action==='archive'?'归档':'重放'}} · 账号ID {{item.actorId}}</b><p>{{item.reason}}</p><small>{{time(item.createdAt)}} · 请求 {{item.requestId}}</small></article>
   </section><section v-else class="empty">选择消息查看尝试和人工处理记录。</section>
  </div>
 </section>
</template>
<script setup>
import {ref,computed,onMounted} from 'vue'
import {call} from './api.js'
const props=defineProps({token:String,user:Object})
const side=ref('supply'),state=ref('DEAD'),summary=ref({}),detail=ref(null),reason=ref(''),busy=ref(false),notice=ref(''),pending=ref(null)
const key='aero-messaging-pending-'+props.user.userId
try{pending.value=JSON.parse(sessionStorage.getItem(key))}catch{}
const base=()=>side.value==='supply'?'/supply-api/messaging':'/ext/messaging'
const states=computed(()=>side.value==='supply'?['PENDING','IN_FLIGHT','DEAD','SENT']:['RETRY','PROCESSING','DEAD','RESOLVED','ARCHIVED'])
const label=x=>({PENDING:'待发送',IN_FLIGHT:'等待发布确认',DEAD:'已停止自动重试',SENT:'发布已确认',RETRY:'等待重试',PROCESSING:'处理中',RESOLVED:'消费已完成',ARCHIVED:'已归档',CONFIRMED:'发布已确认',LEASE_EXPIRED:'租约超时 · 结果待恢复',FENCED:'已由后续操作接管'}[x]||x||'处理中')
const time=x=>x?new Date(x).toLocaleString('zh-CN',{hour12:false}):'—'
async function load(){busy.value=true;try{summary.value=await call(base()+(state.value?'?state='+state.value:''),props.token)}catch(e){notice.value=e.message;summary.value={}}finally{busy.value=false}}
async function switchSide(value){side.value=value;detail.value=null;state.value='DEAD';await load()}
async function open(id){busy.value=true;try{detail.value=await call(base()+'/'+id,props.token);reason.value=''}catch(e){notice.value=e.message;detail.value=null}finally{busy.value=false}}
async function act(action){if(!window.confirm(action==='archive'?'归档后保留原文和处置记录，不再自动处理。确认归档？':'确认根因已修复，并重新处理原消息？'))return;pending.value={side:side.value,id:detail.value.id,action,body:{requestId:crypto.randomUUID(),version:detail.value.version,reason:reason.value.trim()}};sessionStorage.setItem(key,JSON.stringify(pending.value));await sendPending()}
async function sendPending(){if(!pending.value)return;busy.value=true;const p=pending.value;try{await call((p.side==='supply'?'/supply-api/messaging':'/ext/messaging')+'/'+p.id+'/'+p.action,props.token,'POST',p.body);pending.value=null;sessionStorage.removeItem(key);notice.value=p.action==='archive'?'已归档并留痕':'原消息已进入重试队列，请刷新核对结果';side.value=p.side;await open(p.id);await load()}catch(e){notice.value=e.message;if(!e.uncertain){pending.value=null;sessionStorage.removeItem(key)}}finally{busy.value=false}}
defineExpose({refresh:load})
onMounted(load)
</script>
