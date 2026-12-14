<template>
  <div class="shell">
    <div class="module-content">
        <div class="intro"><div><p class="eyebrow">EXCEPTION CENTER / {{user.empNo}}</p><h1>异常处置中心</h1><p class="muted">核对生产提交，跟进供料异常，查看各自来源的最新证据。</p></div><button class="secondary" @click="refreshActive" :disabled="busy">刷新列表</button></div>
        <div v-if="manager || user.roles.includes('OPERATOR')" class="center-filters"><button :class="mode==='cases'?'primary':'secondary'" @click="switchMode('cases')" :disabled="busy">异常工单</button><button :class="mode==='commands'?'primary':'secondary'" @click="switchMode('commands')" :disabled="busy">全部提交</button><template v-if="['cases','commands'].includes(mode)"><label class="sr-only" for="case-state">状态筛选</label><select id="case-state" v-model="filter" @change="load(false)" :disabled="busy"><option value="">全部状态</option><option v-for="state in filters" :key="state" :value="state">{{label(state)}}</option></select><span class="hint">按创建时间排序 · 每页30条</span></template></div>
        <div class="center-filters"><button class="secondary" @click="switchMode('supply')" :disabled="busy">供料异常</button><button v-if="diagnostics" class="secondary" @click="switchMode('messaging')" :disabled="busy">消息诊断</button><span class="hint">当前：{{mode==='supply'?'供料异常':mode==='messaging'?'消息诊断':mode==='cases'?'报工异常':'报工提交'}}</span></div>
        <SupplyAlertsPanel v-if="mode==='supply'" ref="supplyPanel" :token="token" :user="user" />
        <MessagingPanel v-else-if="mode==='messaging' && diagnostics" ref="messagingPanel" :token="token" :user="user" />
        <div v-else class="center-layout">
          <section class="panel case-list"><h2>{{mode==='cases'?'需要跟进的异常':'服务端提交记录'}}</h2><p v-if="!rows.length" class="empty">{{loading?'正在读取…':'暂无可见记录'}}</p><button v-for="row in rows" :key="row.id" class="case-row" :class="{active:detail?.id===row.id}" @click="open(row.id)" :disabled="busy"><span class="case-title"><b>{{row.woNo}} / {{row.opSeq}}</b><span class="badge">{{label(row.caseStatus || row.status)}}</span></span><span>{{row.reportedFor}} · {{row.payload.reportQty}} 件 · {{time(row.receivedAt)}}</span><span class="case-note">{{row.message}}</span><small>{{row.assigneeEmp ? '处理人 '+row.assigneeEmp : row.caseId ? '待认领' : label(row.status)}}</small></button><button v-if="cursor" class="secondary" @click="load(true)" :disabled="busy || loading">加载更多</button></section>
          <section class="panel case-detail" v-if="detail">
            <div class="panel-heading"><div><p class="eyebrow">COMMAND / {{detail.id.slice(0,8)}}</p><h2>{{detail.woNo}} · 工序 {{detail.opSeq}}</h2></div><button class="quiet" @click="open(detail.id)" :disabled="busy">刷新详情</button></div>
            <div class="status-grid"><div><small>生产提交</small><strong>{{label(detail.status)}}</strong></div><div><small>异常处置</small><strong>{{label(detail.exception?.status)}}</strong></div><div><small>工时联动</small><strong>{{linkLabel(detail.laborState)}}</strong></div><div><small>进度投影</small><strong>{{linkLabel(detail.progressState)}}</strong></div></div>
            <p class="notice">{{detail.message}}</p><p v-if="detail.uncertain" class="hint danger">历史执行结果不确定：只核对原回执，不重发，不换键，不放弃。</p>
            <p v-if="detail.exception?.attentionLevel && detail.uncertain" class="notice">跟进提醒 · {{detail.exception.attentionLevel===2?'已升级主管跟进':'结果未确认已超时'}} · 责任人：{{detail.exception.assigneeEmp || '待班组长认领'}}。请核对原回执，禁止换键重报。</p>
            <p v-if="detail.exception?.resolutionCode" class="hint">关闭结果：{{resolutionLabel(detail.exception.resolutionCode)}}</p>
            <dl class="facts"><dt>提交人 / 代报对象</dt><dd>{{detail.ownerEmp}} / {{detail.reportedFor}}</dd><dt>报工回执</dt><dd>{{detail.receipt?.reportNo || '尚未确认'}}</dd><dt>离线采集版本 / 批准版本</dt><dd>{{detail.observedRevision}} / {{detail.reviewedRevision ?? '未批准'}}</dd><dt>登记时快照版本</dt><dd>{{detail.snapshot.revision}}</dd><dt>异常认领人</dt><dd>{{detail.exception?.assigneeEmp || '未认领'}}</dd></dl>
            <div class="center-actions"><button class="secondary" @click="reconcile" :disabled="busy">{{busy?'处理中…':'核对报工与联动'}}</button><button v-if="isOwner && ['REGISTERED','REVIEW','REJECTED'].includes(detail.status) && !detail.uncertain" class="secondary" @click="dispatch" :disabled="busy">原命令提交</button></div>
            <p class="hint">核对只读取生产记录。批准新版本后，仍需原提交人登录发送。进度“已观察一致”表示两侧当前版本与数量一致。</p>
            <AnalysisPanel :command="detail" :token="token" :manager="manager" :assigned="assigned" :disabled="busy" @adopted="open(detail.id)" />
            <template v-if="manager && detail.exception">
              <label>处置说明<textarea v-model="reason" rows="3" maxlength="500" placeholder="说明核对结果、原因或下一步安排；操作将留痕"></textarea></label>
              <div class="center-actions"><button v-if="['OPEN','VERIFYING'].includes(detail.exception.status) && !detail.exception.assigneeId" class="primary" @click="act('claim')" :disabled="busy || !reason.trim()">认领异常</button><template v-if="assigned"><button v-if="detail.exception.status==='CLAIMED'" class="secondary" @click="act('start')" :disabled="busy || !reason.trim()">开始处置</button><button class="secondary" @click="act('note')" :disabled="busy || !reason.trim()">记录说明</button><button v-if="!detail.uncertain && ['REGISTERED','REVIEW','REJECTED'].includes(detail.status) && detail.exception.status!=='RESOLVED'" class="secondary" @click="act('review')" :disabled="busy || !reason.trim()">核对并批准当前版本</button><button v-if="detail.exception.status!=='RESOLVED'" class="primary" @click="act('resolve')" :disabled="busy || !reason.trim() || !canResolve">证据齐全，关闭异常</button><button v-else class="secondary" @click="act('reopen')" :disabled="busy || !reason.trim()">重开异常</button></template></div>
            </template>
            <template v-if="isOwner && !detail.uncertain && ['REGISTERED','REVIEW','REJECTED'].includes(detail.status)"><label>放弃原因<input v-model="abandonReason" maxlength="500" placeholder="仅对确认未入账的命令可用"></label><button class="danger" @click="abandon" :disabled="busy || !abandonReason.trim()">放弃未入账命令</button></template>
            <h3>工序快照对照</h3><p class="hint">登记快照来自首次联网登记；最新核对快照来自下列证据，可能随生产继续变化。</p><div class="diff-scroll"><table class="diff-table"><thead><tr><th>字段</th><th>登记时</th><th>最新核对</th></tr></thead><tbody><tr v-for="field in diffFields" :key="field.key" :class="{changed:currentOperation && String(detail.snapshot[field.key])!==String(currentOperation[field.key])}"><td>{{field.name}}</td><td>{{detail.snapshot[field.key] ?? '—'}}</td><td>{{currentOperation?.[field.key] ?? '未读取'}}</td></tr></tbody></table></div>
            <h3>原始报工内容</h3><pre>{{JSON.stringify(detail.payload,null,2)}}</pre>
            <h3>提交与核对轨迹</h3><div v-for="attempt in detail.attempts" :key="attempt.id" class="timeline"><b>#{{attempt.sequence}} {{attempt.action==='DISPATCH'?'提交':'核对'}} · {{attempt.outcome || '执行中'}}</b><p>{{attempt.message || '等待结果'}}<small> {{time(attempt.startedAt)}}</small></p><small>向生产服务发送：{{attempt.outbound?'是':'否'}} · 操作账号ID {{attempt.actorId}}</small></div>
            <h3>处置留痕</h3><p v-if="!detail.actions.length" class="hint">暂无人工处置</p><div v-for="item in detail.actions" :key="item.id" class="timeline"><b>{{item.actorEmp}} · {{actionLabels[item.action] || item.action}}</b><p>{{item.reason}}</p><small>{{label(item.beforeState)}} → {{label(item.afterState)}} · {{time(item.createdAt)}}</small></div>
            <h3>证据快照 <small>最近40条</small></h3><details v-for="item in detail.evidence" :key="item.id"><summary>{{evidenceLabels[item.kind] || item.kind}} · {{time(item.collectedAt)}}</summary><pre>{{JSON.stringify(item.data,null,2)}}</pre></details>
          </section><section v-else class="panel empty">选择左侧记录，查看状态、回执与处置轨迹。</section>
        </div>
      <div v-if="notice" role="alert" class="notice floating-notice">{{notice}}<button class="quiet" @click="notice=''">关闭</button></div>
    </div>
  </div>
</template>
<script setup>
import {useModuleSession} from './session.js'
import {computed,onMounted,ref} from 'vue'
import {call} from './api.js'
import AnalysisPanel from './AnalysisPanel.vue'
import SupplyAlertsPanel from './SupplyAlertsPanel.vue'
import MessagingPanel from './MessagingPanel.vue'
const {user,token}=useModuleSession()
const mode=ref('cases'),filter=ref(''),rows=ref([]),cursor=ref(null),detail=ref(null),busy=ref(false),loading=ref(false),notice=ref(''),reason=ref(''),abandonReason=ref('')
const manager=computed(()=>user.value?.roles.some(r=>['ADMIN','TEAM_LEADER','SUPERVISOR'].includes(r)))
const diagnostics=computed(()=>user.value?.roles.includes('ADMIN') || user.value?.roles.includes('SUPERVISOR') && user.value?.workshop==='全厂')
const supplyPanel=ref(null),messagingPanel=ref(null)
function initialMode(){mode.value=new URLSearchParams(location.search).get('tab')==='supply'||!manager.value&&!user.value?.roles.includes('OPERATOR')?'supply':'cases'}
function refreshActive(){if(mode.value==='supply')return supplyPanel.value?.refresh();if(mode.value==='messaging')return messagingPanel.value?.refresh();return load(false)}
const isOwner=computed(()=>detail.value && String(detail.value.ownerId)===String(user.value?.userId))
const assigned=computed(()=>String(detail.value?.exception?.assigneeId)===String(user.value?.userId))
const canResolve=computed(()=>detail.value?.status==='ABANDONED'||detail.value?.status==='ACCEPTED'&&detail.value?.progressState==='OBSERVED'&&(detail.value?.receipt?.revoked?detail.value?.laborState==='REVOKED':detail.value?.laborState==='CONFIRMED'))
const currentOperation=computed(()=>{for(const item of detail.value?.evidence || []){const op=item.kind==='LINKAGE'?item.data.authoritativeOperation:['CURRENT_STATE','REVIEW_APPROVAL'].includes(item.kind)?item.data.operation:null;if(op)return op}return null})
const diffFields=[{key:'revision',name:'版本'},{key:'status',name:'工序状态'},{key:'doneQty',name:'累计报工'},{key:'ngQty',name:'不良数'},{key:'assigneeId',name:'派工人员'},{key:'holdReason',name:'挂起原因'}]
const filters=computed(()=>mode.value==='cases'?['ATTENTION','OPEN','CLAIMED','IN_PROGRESS','VERIFYING','RESOLVED']:['REGISTERED','SENDING','ACCEPTED','REJECTED','UNKNOWN','REVIEW','ABANDONED'])
const labels={OPEN:'待认领',CLAIMED:'已认领',IN_PROGRESS:'处置中',VERIFYING:'待核对关闭',RESOLVED:'已关闭',REGISTERED:'已登记待提交',SENDING:'正在核对 / 提交',ACCEPTED:'报工已接收',REJECTED:'已明确拒绝',UNKNOWN:'结果不确定',REVIEW:'需要复核',ABANDONED:'已放弃',CONFIRMED:'已确认',OBSERVED:'已观察一致',WAITING:'等待同步',NO_ACCESS:'当前角色无权核对',REVOKED:'原报工已撤销'}
const actionLabels={claim:'认领',start:'开始处置',note:'记录说明',review:'批准新版本',resolve:'关闭',reopen:'重开',abandon:'放弃',attention:'超时跟进提醒',analysis_note:'审核分析草案'}
const evidenceLabels={REGISTRATION:'登记时快照',RECEIPT:'原报工回执',RECEIPT_SEARCH:'回执检索记录',CURRENT_STATE:'提交前状态',LINKAGE:'工时和进度核对',REVIEW_APPROVAL:'版本复核批准'}
function label(value){return value==='ATTENTION'?'超时待跟进':labels[value] || (value==='UNKNOWN'?'未确认':value) || '无异常工单'}
function resolutionLabel(value){return {PRODUCTION_CONFIRMED:'有效报工与联动已核对',REVOCATION_CONFIRMED:'撤销报工与联动已核对',ABANDONED:'未入账命令已放弃'}[value]||value}
function linkLabel(value){return value==='UNKNOWN'?'尚未确认':value==='MISMATCH'?'内容不一致':label(value)}
function time(value){return value?new Date(value).toLocaleString('zh-CN',{hour12:false}):'—'}
async function api(path,method='GET',body){return call(path,token.value,method,body)}
function fail(e){notice.value=e.message;if(e.code==='AUTH')logout()}
async function switchMode(value){mode.value=value;filter.value='';await load(false)}
async function load(more=false){if(['supply','messaging'].includes(mode.value))return;loading.value=true;try{const data=await api((mode.value==='cases'?'/ext/exceptions':'/ext/terminal/commands')+'?limit=30'+(filter.value?'&state='+filter.value:'')+(more&&cursor.value?'&cursor='+encodeURIComponent(cursor.value):''));rows.value=more?[...rows.value,...data.records]:data.records;cursor.value=data.nextCursor}catch(e){fail(e)}finally{loading.value=false}}
async function open(id){busy.value=true;try{detail.value=await api('/ext/terminal/commands/'+id);reason.value='';abandonReason.value=''}catch(e){fail(e)}finally{busy.value=false}}
async function run(operation,success){busy.value=true;try{await operation();detail.value=await api('/ext/terminal/commands/'+detail.value.id);notice.value=success;await load(false);return true}catch(e){fail(e);if(detail.value)try{detail.value=await api('/ext/terminal/commands/'+detail.value.id)}catch{}return false}finally{busy.value=false}}
async function act(action){if(await run(()=>api('/ext/exceptions/'+detail.value.exception.id+'/actions','POST',{version:detail.value.exception.version,action,reason:reason.value.trim()}),'处置已记录'))reason.value=''}
async function reconcile(){await run(()=>api('/ext/terminal/commands/'+detail.value.id+'/reconcile','POST'),'核对完成，请查看各项状态')}
async function dispatch(){await run(()=>api('/ext/terminal/commands/'+detail.value.id+'/dispatch','POST'),'已核对提交结果；以报工回执为准')}
async function abandon(){if(!window.confirm('放弃这条未入账命令？原内容和处置记录会保留。'))return;await run(()=>api('/ext/terminal/commands/'+detail.value.id+'/abandon','POST',{version:detail.value.version,action:'abandon',reason:abandonReason.value.trim()}),'命令已放弃并保留记录')}
onMounted(async()=>{if(user.value){initialMode();await load(false);const linked=new URLSearchParams(location.search).get('command');if(linked&&/^[0-9a-f-]{36}$/i.test(linked))await open(linked)}})
</script>
