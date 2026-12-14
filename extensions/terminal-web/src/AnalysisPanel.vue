<template>
  <section class="analysis-panel" aria-label="异常诊断助手">
    <div class="panel-heading"><h3>异常诊断助手</h3><span class="badge">证据 · 规程 · 人工审核</span></div>
    <p class="hint">分析固定在本条命令，读取证据和演示规程，生成可审核的处置说明。不会替你报工、批准版本或关闭异常。</p>
    <label>分析问题<input v-model="question" maxlength="1000" placeholder="例如：这条命令为什么需要复核，下一步由谁处理？" :disabled="active || disabled"></label>
    <div class="center-actions"><button class="secondary" @click="start" :disabled="active || loading || disabled || command.status==='SENDING'">{{active?'分析进行中…':'分析此异常'}}</button><button v-if="job" class="quiet" @click="refresh" :disabled="loading">刷新分析状态</button><select v-if="command.analyses?.length" aria-label="分析历史" @change="selectHistory($event.target.value)"><option value="">查看最近分析</option><option v-for="history in command.analyses" :key="history.id" :value="history.id">{{new Date(history.createdAt).toLocaleString('zh-CN')}} · {{jobLabel(history.status)}}</option></select></div>
    <p v-if="message" class="notice" role="status">{{message}}</p>
    <template v-if="job">
      <p class="hint">任务 {{job.id.slice(0,8)}} · {{jobLabel(job.status)}} · {{new Date(job.createdAt).toLocaleString('zh-CN')}}</p>
      <p v-if="['FAILED','INTERRUPTED'].includes(job.status)" class="notice">{{job.message}}。可新建分析，原任务记录保留。</p>
      <p v-if="job.stale && !job.adoptedAt" class="notice analysis-stale">分析依据已变化或超过10分钟，请重新分析。原草案保留，不能直接采用。</p>
      <p v-if="job.adoptedAt" class="notice">这份草案已经人工审核并保存为处置说明。</p>
      <template v-if="job.result">
        <p class="model-mode" :class="{fallback:job.result.mode!=='llm'}">{{job.result.mode==='llm'?'模型辅助分析':'规则诊断'}} {{job.result.modelName || ''}} · {{job.result.modelStatus}}</p>
        <div v-for="group in groups" :key="group.key" class="analysis-group"><h4>{{group.title}}</h4><p v-if="!job.result[group.key]?.length" class="hint">{{group.key==='hypotheses'?'没有具备依据的额外原因假设。':'暂无此项。'}}</p><article v-for="(item,index) in job.result[group.key]" :key="index"><p>{{item.text}}</p><div><a v-for="ref in item.evidence" :key="ref" :href="'#analysis-'+job.id+'-'+ref">{{ref}}</a></div></article></div>
        <h4>可审核处置草案</h4><label class="sr-only" for="analysis-draft">诊断草案</label><textarea id="analysis-draft" v-model="draftText" rows="6" maxlength="500" :disabled="!!job.adoptedAt"></textarea><p class="hint">{{draftText.length}} / 500 字。请核对后修改；保存仅增加人工处置说明，异常状态保持不变。</p>
        <button v-if="manager && command.exception" class="primary" @click="adopt" :disabled="loading || disabled || active || !assigned || job.stale || !!job.adoptedAt || !draftText.trim() || command.exception.status==='RESOLVED'">审核并保存为处置说明</button>
        <p v-if="manager && !assigned" class="hint">请先认领异常，再重新分析后审核草案。</p>
        <details><summary>查看分析依据与规程版本</summary><p class="hint">快照摘要 {{job.snapshotHash?.slice(0,16)}} · {{job.result.promptVersion}}。资料来自不同读取时点。</p><details v-for="item in job.snapshot.evidence" :key="item.id" :id="'analysis-'+job.id+'-'+item.id"><summary>{{item.id}} · {{evidenceName(item.tool)}} · {{item.status==='ok'?'已读取':'读取失败'}}</summary><pre>{{JSON.stringify(item.data ?? item.error,null,2)}}</pre></details><article v-for="procedure in job.snapshot.procedures" :key="procedure.id" :id="'analysis-'+job.id+'-'+procedure.id" class="procedure"><h4>{{procedure.title}} · {{procedure.id}}</h4><p class="hint">项目演示规程，非航空行业质量规范 · 生效 {{procedure.effective_from}}</p><p>{{procedure.content}}</p></article></details>
        <details><summary>工具调用记录与局限</summary><p v-for="(step,i) in job.result.trace" :key="i" class="hint">{{evidenceName(step.tool)}} · {{step.status}}</p><p v-for="item in job.result.limitations" :key="item" class="hint">{{item}}</p></details>
      </template>
    </template>
  </section>
</template>
<script setup>
import {computed,onBeforeUnmount,ref,watch} from 'vue'
import {call} from './api.js'
const props=defineProps({command:Object,token:String,manager:Boolean,assigned:Boolean,disabled:Boolean})
const emit=defineEmits(['adopted'])
const question=ref(''),job=ref(null),message=ref(''),draftText=ref(''),loading=ref(false)
const groups=[{key:'facts',title:'已确认事实'},{key:'hypotheses',title:'原因假设 · 待确认'},{key:'actions',title:'建议下一步'},{key:'unknowns',title:'缺失或不能确认的信息'}]
const active=computed(()=>['QUEUED','RUNNING'].includes(job.value?.status))
let timer,selection=0,pendingRequest=null
const api=(path,method='GET',body)=>call(path,props.token,method,body)
function jobLabel(value){return {QUEUED:'等待分析',RUNNING:'读取证据与分析中',COMPLETED:'分析完成',FAILED:'分析失败',INTERRUPTED:'分析中断'}[value]||value}
function evidenceName(value){return {get_command_evidence:'原始命令',get_case_evidence:'异常记录',get_attempt_evidence:'提交尝试',get_exception_evidence:'命令与异常证据',get_linkage_evidence:'工时进度证据',get_current_operation:'当前工序',get_material_evidence:'领料凭证',search_procedures:'适用规程检索'}[value]||value}
function setJob(value){const changed=job.value?.id!==value.id||!job.value?.result&&value.result;job.value=value;if(changed)draftText.value=value.adoptedText||value.result?.draft||'';clearTimeout(timer);if(active.value)timer=setTimeout(refresh,1200)}
async function refresh(){if(!job.value)return;const id=job.value.id,version=selection;try{const value=await api('/ext/analyses/'+id);if(version===selection)setJob(value)}catch(e){if(version===selection){message.value=e.message;clearTimeout(timer)}}}
async function selectHistory(id){if(!id)return;const version=++selection;clearTimeout(timer);loading.value=true;try{const value=await api('/ext/analyses/'+id);if(version===selection)setJob(value)}catch(e){message.value=e.message}finally{loading.value=false}}
async function start(){message.value='';loading.value=true;const version=++selection;pendingRequest ||= {requestId:crypto.randomUUID(),question:question.value};try{const value=await api('/ext/terminal/commands/'+props.command.id+'/analyses','POST',pendingRequest);pendingRequest=null;if(version===selection)setJob(value)}catch(e){message.value=e.message;if(!e.uncertain)pendingRequest=null}finally{loading.value=false}}
async function adopt(){loading.value=true;try{const value=await api('/ext/analyses/'+job.value.id+'/adopt','POST',{caseVersion:props.command.exception.version,text:draftText.value.trim()});setJob(value);message.value='已保存审核说明，没有执行生产操作或关闭异常。';emit('adopted')}catch(e){message.value=e.message;await refresh()}finally{loading.value=false}}
watch(()=>props.command.id,()=>{selection++;clearTimeout(timer);pendingRequest=null;job.value=null;message.value='';question.value='';draftText.value='';if(props.command.analyses?.length)selectHistory(props.command.analyses[0].id)},{immediate:true})
watch(()=>[props.command.version,props.command.exception?.version],()=>{if(job.value)refresh()})
onBeforeUnmount(()=>{selection++;clearTimeout(timer)})
</script>
