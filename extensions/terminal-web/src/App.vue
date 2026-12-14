<template>
  <div class="shell">
    <div class="module-content">
        <div class="intro"><div><p class="eyebrow">SHOP FLOOR / {{user.empNo}}</p><h1>生产工作台</h1><p class="muted">扫描工单，核对工序，记录本次产出。</p></div><div class="queue-summary"><b>{{pendingCount}}</b><span>本机待上传</span></div></div>
        <div v-if="notice" role="alert" class="notice">{{notice}}<button class="quiet" @click="notice=''">关闭</button></div>
        <div class="workspace">
          <section class="panel order-panel">
            <div class="panel-heading"><h2><span>01</span> 工单与工序</h2><button class="quiet" @click="loadTasks" :disabled="!online || busy">刷新任务</button></div>
            <form class="scan-form" @submit.prevent="openWork"><label class="sr-only" for="work-code">工单码</label><input id="work-code" v-model="workCode" placeholder="扫描枪 / 输入工单号" autocomplete="off"><button class="primary" :disabled="busy || !workCode.trim()">读取</button></form>
            <button class="camera-button" @click="startCamera" :disabled="!online">使用摄像头扫码</button>
            <details v-if="tasks.length"><summary>我的派工 / 最近工单（{{tasks.length}}）</summary><button v-for="task in tasks" :key="task.woNo+'-'+task.opSeq" class="task" @click="chooseTask(task)"><strong>{{task.woNo}}</strong><span>{{task.opSeq ? '工序 '+task.opSeq : task.status}}</span></button></details>
            <template v-if="snapshot">
              <div class="order-title"><b>{{snapshot.order.woNo}}</b><span class="badge">{{snapshot.order.status}}</span></div><p class="muted">{{snapshot.order.partNo}} · {{snapshot.order.workshop}} · 计划 {{snapshot.order.planQty}} 件</p>
              <p class="hint">快照 {{formatDate(snapshot.cachedAt)}}<button class="quiet" @click="reloadSnapshot" :disabled="!online || busy">联网刷新</button></p>
              <RouterLink class="nav-link" :to="{name:'factory',query:{wo:snapshot.order.woNo}}">让 Agent 调查此工单</RouterLink>
              <div class="operations"><button v-for="op in visibleOperations" :key="op.opSeq" class="operation" :class="{selected: selectedSeq===op.opSeq}" @click="selectOperation(op)"><span class="op-number">{{op.opSeq}}</span><span><strong>{{op.opName}}</strong><small>{{op.status}} · 已报 {{op.doneQty||0}} / {{op.planQty}}</small></span><span class="arrow">→</span></button></div>
              <p v-if="!visibleOperations.length" class="hint">没有当前账号可操作的派工。班组长可在课程页面安排。</p>
              <div v-if="operation" class="operation-actions"><span class="badge">工序 {{operation.opSeq}} · 版本 {{operation.revision}}</span><button class="secondary" @click="startOperation" :disabled="!online || busy || operation.status!=='待开工' || !canReport">联网开工</button></div>
            </template>
            <div v-else class="empty"><span>⌁</span><p>等待工单</p><small>离线时可读取当前账号已缓存的工单。</small></div>
          </section>
          <section class="panel report-panel">
            <div class="panel-heading"><h2><span>02</span> 本次报工</h2><span v-if="operation" class="badge">{{operation.opName}}</span></div>
            <form @submit.prevent="queueReport">
              <label>报工工号<input v-model="form.empNo" :disabled="!canDelegate" required maxlength="40"></label>
              <div class="field-pair"><label>完成数量 / 件<input v-model="form.reportQty" type="number" min="1" step="1" required></label><label>不良数量 / 件<input v-model="form.ngQty" type="number" min="0" step="1" required></label></div>
              <div class="field-pair"><label>准备工时 / h<input v-model="form.prepHours" type="number" min="0" max="12" step="0.01" required></label><label>加工工时 / h<input v-model="form.runHours" type="number" min="0" max="12" step="0.01" required></label></div>
              <template v-if="Number(form.ngQty)>0"><label>拟处置方式<select v-model="form.disposition"><option>返工</option><option>返修</option><option>报废</option><option>让步接收</option></select></label><label>缺陷项<input v-model="form.defectItem" maxlength="120" required></label></template>
              <div class="report-summary"><span>合格 {{Math.max(0,Number(form.reportQty)-Number(form.ngQty))||0}} 件</span><strong>{{(Number(form.prepHours)+Number(form.runHours)).toFixed(2)}} h</strong></div>
              <button class="primary submit" :disabled="busy || !canReport || !operation || operation.status!=='加工中' || hasUnresolvedOperation">保存本次报工</button>
              <p class="hint">先写入本机队列。联网时自动上传，收到生产服务回执后才算已接收。同一道工序有未确认命令时，先处理原命令。</p>
              <p v-if="!canReport" class="hint">当前角色可查看；报工使用工人或班组长账号。</p>
            </form>
          </section>
        </div>
        <section class="panel queue-panel">
          <div class="panel-heading"><h2><span>03</span> 本机提交记录</h2><button class="secondary" @click="syncQueue" :disabled="!online || syncing">{{syncing ? '正在补传…' : '重试待上传'}}</button></div>
          <div v-if="!commands.length" class="queue-empty">还没有本机记录。其他终端和课程页面的数据不会出现在此处。</div>
          <article v-for="command in [...commands].reverse()" :key="command.id" class="command" :data-status="command.status">
            <div><span class="state" :class="command.status">{{statusLabels[command.status]}}</span><strong>{{command.payload.woNo}} / {{command.payload.opSeq}}</strong><p>{{command.payload.reportQty}} 件 · {{command.payload.empNo}} · {{formatDate(command.capturedAt)}}</p><small class="mono">{{command.id}}</small></div>
            <div class="command-result"><b v-if="command.receipt">{{command.receipt.reportNo}}</b><p>{{command.message}}</p><small>上传尝试 {{command.attempts}} 次</small><button v-if="command.status==='conflict'" class="quiet" @click="reviewCommand(command)">查看并复核</button></div>
          </article>
        </section>
        <footer><RouterLink to="/supply">打开批次供料中心 →</RouterLink> · <RouterLink to="/exceptions">打开服务端异常中心 →</RouterLink><p>课程验收版保持独立 · 本机队列不保存登录令牌 · 终端时间不替代服务器业务日期</p></footer>
    </div>
    <dialog ref="cameraDialog"><div class="panel-heading"><h2>扫描工单二维码</h2><button class="quiet" @click="stopCamera">关闭</button></div><video ref="cameraVideo" autoplay playsinline></video><p class="hint">仅识别工单码，不会上传视频。</p></dialog>
    <dialog ref="reviewDialog"><h2>命令需要人工复核</h2><template v-if="review"><p>{{review.message}}</p><pre>{{JSON.stringify(review.payload,null,2)}}</pre><p class="hint">结果不确定的命令可能已经入账，不能换键重报。版本冲突请到异常中心由班组长认领、核对并批准后，再用原账号提交。</p><p><RouterLink to="/exceptions">打开异常中心 →</RouterLink></p><button class="secondary" @click="retryReview">用原请求号重新核对</button><button class="quiet" @click="reviewDialog.close()">保留并关闭</button></template></dialog>
  </div>
</template>

<script setup>
import {useModuleSession} from './session.js'
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ApiError, call } from './api.js'
import { newCommand, parseWorkCode, statusLabels } from './domain.js'
import { commandsFor, readSnapshot, saveCommand, saveSnapshot } from './storage.js'
import { uploadCommand } from './uploader.js'

const {user,token}=useModuleSession()
const online=ref(navigator.onLine), notice=ref(''), busy=ref(false), syncing=ref(false), tasks=ref([]), commands=ref([])
const workCode=ref(''), snapshot=ref(null), selectedSeq=ref(null)
const cameraDialog=ref(null), cameraVideo=ref(null), reviewDialog=ref(null), review=ref(null)
const form=reactive({empNo:user.value?.empNo||'',reportQty:1,ngQty:0,prepHours:0,runHours:0,disposition:'返工',defectItem:''})
const canDelegate=computed(()=>user.value?.roles.some(r=>['ADMIN','TEAM_LEADER'].includes(r)))
const canReport=computed(()=>canDelegate.value || user.value?.roles.includes('OPERATOR'))
const visibleOperations=computed(()=>!snapshot.value ? [] : user.value?.roles.includes('OPERATOR') && !canDelegate.value
  ? snapshot.value.operations.filter(op=>snapshot.value.assignments.some(a=>a.opSeq===op.opSeq&&a.empNo===user.value.empNo&&a.status!=='已取消')) : snapshot.value.operations)
const operation=computed(()=>visibleOperations.value.find(op=>op.opSeq===selectedSeq.value))
const pendingCount=computed(()=>commands.value.filter(c=>['pending','sending'].includes(c.status)).length)
const hasUnresolvedOperation=computed(()=>commands.value.some(c=>c.payload.woNo===operation.value?.woNo&&c.payload.opSeq===selectedSeq.value&&['pending','sending','conflict'].includes(c.status)))
let deviceId=localStorage.getItem('aero-terminal-device')
if (!deviceId) {deviceId=crypto.randomUUID();localStorage.setItem('aero-terminal-device',deviceId)}
function formatDate(value){return value ? new Date(value).toLocaleString('zh-CN',{hour12:false}) : '—'}
function say(error){notice.value=error.message||String(error)}
async function api(path,method='GET',body){return call(path,token.value,method,body)}
async function refreshCommands(){if(user.value)commands.value=await commandsFor(user.value.userId)}
async function loadTasks(){if(!user.value||!online.value)return;const owner=String(user.value.userId),startedToken=token.value;const sameSession=()=>user.value&&String(user.value.userId)===owner&&token.value===startedToken;try{
  if(user.value.roles.includes('OPERATOR')&&!canDelegate.value){
    const all=[]
    const empNo=user.value.empNo
    for(let page=1;page<=20;page++){const data=await call('/labor/assignment/page?size=200&page='+page,startedToken);if(!sameSession())return;all.push(...data.records.filter(a=>a.empNo===empNo&&a.status!=='已取消'));if(page*200>=data.total)break}
    if(sameSession())tasks.value=all
  }else{const data=await call('/order/work-order/page?size=50',startedToken);if(sameSession())tasks.value=data.records}
}catch(e){if(sameSession())say(e)}}
async function fetchSnapshot(woNo){
  const order=await api('/order/work-order/'+encodeURIComponent(woNo))
  const [operations,assignments]=await Promise.all([api('/process/operation?woNo='+encodeURIComponent(woNo)),api('/labor/assignment/page?size=200&woNo='+encodeURIComponent(woNo))])
  const data={order,operations,assignments:assignments.records}
  await saveSnapshot(user.value.userId,woNo,data)
  return readSnapshot(user.value.userId,woNo)
}
async function openWork(){busy.value=true;try{
  const parsed=parseWorkCode(workCode.value)
  let data
  if(online.value){try{data=await fetchSnapshot(parsed.woNo)}catch(e){if(e.code==='AUTH'||!e.uncertain)throw e;data=await readSnapshot(user.value.userId,parsed.woNo);if(!data)throw e;notice.value='网络不可用，正在读取本机快照'}}
  else data=await readSnapshot(user.value.userId,parsed.woNo)
  if(!data)throw new Error('本机没有该工单缓存，请先联网读取')
  snapshot.value=data
  const chosen=visibleOperations.value.find(op=>op.opSeq===parsed.opSeq)||visibleOperations.value.find(op=>op.status==='加工中'||op.status==='待开工')||visibleOperations.value[0]
  if(chosen)selectOperation(chosen);else selectedSeq.value=null
  sessionStorage.setItem('aero-terminal-work-'+user.value.userId,'aeromes://work-order/'+parsed.woNo+(selectedSeq.value?'?opSeq='+selectedSeq.value:''))
}catch(e){say(e)}finally{busy.value=false}}
function chooseTask(task){workCode.value='aeromes://work-order/'+task.woNo+(task.opSeq?'?opSeq='+task.opSeq:'');openWork()}
function selectOperation(op){selectedSeq.value=op.opSeq;Object.assign(form,{reportQty:1,ngQty:0,prepHours:0,runHours:0,defectItem:'',disposition:'返工'})}
async function reloadSnapshot(){if(!snapshot.value)return;const seq=selectedSeq.value;workCode.value='aeromes://work-order/'+snapshot.value.order.woNo+(seq?'?opSeq='+seq:'');await openWork()}
async function startOperation(){if(!operation.value)return;busy.value=true;try{
  await api('/process/operation/start','POST',{woNo:operation.value.woNo,opSeq:operation.value.opSeq})
  notice.value='已开工';busy.value=false;await reloadSnapshot()
}catch(e){notice.value=e.uncertain?'开工结果尚未确认，请刷新核对后再操作；不会离线重试开工':e.message}finally{busy.value=false}}
async function queueReport(){if(!operation.value||hasUnresolvedOperation.value)return;busy.value=true;try{
  const actor=canDelegate.value ? {...user.value,empNo:form.empNo.trim()} : user.value
  if(!actor.empNo)throw new Error('请填写已派工人员工号')
  const command=newCommand(actor,deviceId,operation.value,form)
  await saveCommand(command);await refreshCommands();notice.value='已暂存本机。请以“已接收”及报工号判断是否入账'
}catch(e){say(e)}finally{busy.value=false}
  if(online.value)await syncQueue()
}
async function syncQueue(){if(!alive||!user.value||!online.value||syncing.value)return
  if(!navigator.locks){notice.value='浏览器不支持安全的多标签补传锁，请换用当前 Chrome/Edge';return}
  syncing.value=true
  const owner=String(user.value.userId), originalToken=token.value
  try{await navigator.locks.request('aero-terminal-upload-'+owner,{ifAvailable:true},async lock=>{
    if(!lock){notice.value='另一个标签页正在补传';return}
    for(const command of await commandsFor(owner)){
      if(!alive||!user.value||String(user.value.userId)!==owner||token.value!==originalToken)break
      // 上一次标签页被关闭时遗留 sending；Web Lock 获取成功后可安全重查回执。
      if(command.status==='sending'){command.status='pending';await saveCommand(command)}
      if(command.status!=='pending')continue
      const done=await uploadCommand(command,{api:(p,m,b)=>call(p,originalToken,m,b),persist:saveCommand})
      await refreshCommands()
      if(done.needsLogin){notice.value=done.message;break}
      if(done.status==='pending')break // 网络失败不紧密循环，不继续发送后续命令。
    }
  });if(!alive)return;await refreshCommands()
  if(snapshot.value&&commands.value.some(c=>c.status==='accepted'&&c.payload.woNo===snapshot.value.order.woNo)){
    try{const seq=selectedSeq.value;snapshot.value=await fetchSnapshot(snapshot.value.order.woNo);selectedSeq.value=seq}catch(e){say(e)}
  }
}catch(e){say(e)}finally{syncing.value=false}}
function reviewCommand(command){review.value=command;reviewDialog.value.showModal()}
async function retryReview(){if(!online.value){notice.value='请联网后核对';return}const command={...review.value,status:'pending'};await saveCommand(command);reviewDialog.value.close();await refreshCommands();await syncQueue()}
let stream,scanTimer,timer,alive=true
async function startCamera(){if(!('BarcodeDetector'in window)){notice.value='当前浏览器不支持摄像头识别，可使用扫描枪或输入工单号';return}
  try{const detector=new window.BarcodeDetector({formats:['qr_code']});cameraDialog.value.showModal();stream=await navigator.mediaDevices.getUserMedia({video:{facingMode:'environment'}});if(!alive){stopCamera();return}cameraVideo.value.srcObject=stream
    const scan=async()=>{if(!stream)return;try{const hits=await detector.detect(cameraVideo.value);if(hits.length){workCode.value=hits[0].rawValue;stopCamera();await openWork();return}}catch{}scanTimer=setTimeout(scan,350)};scanTimer=setTimeout(scan,500)
  }catch(e){stopCamera();notice.value='无法使用摄像头，请检查权限或手动输入'}}
function stopCamera(){clearTimeout(scanTimer);stream?.getTracks().forEach(track=>track.stop());stream=null;cameraDialog.value?.close()}
function network(){online.value=navigator.onLine;if(online.value)syncQueue()}
function cacheFailed(){notice.value='离线应用壳未缓存成功，请保持联网并重新打开；本机报工队列不受此提示影响'}
onMounted(async()=>{window.addEventListener('online',network);window.addEventListener('offline',network);window.addEventListener('shell-cache-failed',cacheFailed);cameraDialog.value.addEventListener('cancel',stopCamera);timer=setInterval(()=>{if(online.value&&user.value&&!busy.value)syncQueue()},15000);if(user.value){await refreshCommands();const lastWork=sessionStorage.getItem('aero-terminal-work-'+user.value.userId);if(lastWork){workCode.value=lastWork;await openWork()}if(alive){await loadTasks();await syncQueue()}}})
onBeforeUnmount(()=>{alive=false;clearInterval(timer);stopCamera();window.removeEventListener('online',network);window.removeEventListener('offline',network);window.removeEventListener('shell-cache-failed',cacheFailed)})
</script>
