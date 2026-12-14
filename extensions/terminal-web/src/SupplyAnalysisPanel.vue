<template>
 <section class="analysis-panel supply-analysis" aria-label="供料诊断助手">
  <div class="panel-heading"><h3>供料诊断助手</h3><span class="badge">固定批次 · 证据引用</span></div>
  <p class="hint">核对源库存、受影响工单和此批次消息。分析只生成建议，人工审核保存的是跟进说明；解冻、发料及重放需进入原页面操作。</p>
  <p v-if="lot" class="hint">{{lot.materialCode}} / {{lot.supplierLot}} · {{lot.warehouseCode}} <RouterLink :to="'/supply?lot='+lotId">核对源批次</RouterLink></p>
  <label>供料分析问题<input v-model="question" maxlength="1000" placeholder="例如：冻结影响了哪些工单？应先核对质量还是消息同步？" :disabled="active || busy || !!pending"></label>
  <div class="center-actions"><button class="secondary" @click="start" :disabled="active || busy || !!pending">{{active?'正在分析…':'分析此批次'}}</button><button class="quiet" @click="refresh" :disabled="busy">刷新分析与历史</button><select v-if="history.length" v-model="selected" aria-label="供料分析历史" @change="choose" :disabled="busy || !!pending"><option value="">最近10次分析</option><option v-for="h in history" :key="h.id" :value="h.id">{{time(h.createdAt)}} · {{state(h.status)}}</option></select></div>
  <p v-if="pending" class="notice">上次{{pending.action==='create'?'分析登记':'审核说明'}}结果未确认，原内容已保存。<button class="secondary" @click="retry" :disabled="busy">原请求重试 / 核对供料分析</button></p>
  <p v-if="message" class="notice" role="status">{{message}}</p>
  <template v-if="job">
   <p class="hint">任务 {{job.id.slice(0,8)}} · {{state(job.status)}} · {{time(job.createdAt)}}</p>
   <p v-if="job.stale && !job.adoptedAt" class="notice">源批次、库存、关联预留或消息证据已变化，或分析超过10分钟。原草案保留，请重新分析后审核。</p>
   <p v-if="['FAILED','INTERRUPTED'].includes(job.status)" class="notice">{{job.message}}。可以新建分析，原任务保留。</p>
   <p v-if="job.adoptedAt" class="notice">已人工审核保存为跟进说明 · {{time(job.adoptedAt)}}。批次和消息状态未改变。</p>
   <template v-if="job.result">
    <p class="model-mode" :class="{fallback:job.result.mode!=='llm'}">{{job.result.mode==='llm'?'模型辅助分析':'规则诊断'}} · {{job.result.modelName || ''}} {{job.result.modelStatus}}</p>
    <div v-for="group in groups" :key="group.key" class="analysis-group"><h4>{{group.name}}</h4><p v-if="!job.result[group.key]?.length" class="hint">{{group.key==='hypotheses'?'没有具备依据的额外假设。':'暂无此项。'}}</p><article v-for="(item,i) in job.result[group.key]" :key="i"><p>{{item.text}}</p><a v-for="ref in item.evidence" :key="ref" :href="'#supply-analysis-'+job.id+'-'+ref" @click="expandEvidence">{{ref}}</a></article></div>
    <h4>跟进说明草案</h4><label class="sr-only" :for="'supply-draft-'+lotId">供料跟进草案</label><textarea :id="'supply-draft-'+lotId" v-model="draftText" rows="6" maxlength="500" :disabled="!!job.adoptedAt || !!pending"></textarea><p class="hint">{{draftText.length}} / 500 字。请核对并编辑。仅保留分析、来源摘要和审核人，不代替质量签认。</p>
    <button v-if="canReview" class="primary" @click="adopt" :disabled="busy || active || !!pending || job.stale || !!job.adoptedAt || !draftText.trim()">审核并保存供料跟进说明</button><p v-else class="hint">工人可以查看分析，请联系授权人员审核并保存跟进说明。</p>
    <details ref="evidenceDetails"><summary>查看供料证据与规程</summary><p class="hint">来源摘要 {{job.sourceHash?.slice(0,16)}} · 快照 {{job.snapshotHash?.slice(0,16)}} · {{job.result.promptVersion}}。消息证据为采集时点记录。</p><details v-for="e in job.snapshot.evidence" :key="e.id" :id="'supply-analysis-'+job.id+'-'+e.id"><summary>{{e.id}} · {{toolName(e.tool)}}</summary><pre>{{JSON.stringify(e.data ?? e.error,null,2)}}</pre></details><article v-for="p in job.snapshot.procedures" :key="p.id" :id="'supply-analysis-'+job.id+'-'+p.id" class="procedure"><h4>{{p.title}} · {{p.id}}</h4><p class="hint">项目演示规程，非航空行业标准</p><p>{{p.content}}</p></article></details>
    <details><summary>工具调用与局限</summary><p v-for="(t,i) in job.result.trace" :key="i" class="hint">{{toolName(t.tool)}} · {{t.status}}</p><p v-for="text in job.result.limitations" :key="text" class="hint">{{text}}</p></details>
   </template>
  </template>
  <h4 v-if="notes.length">已审核的跟进记录（最近20条）</h4><article v-for="n in notes" :key="n.id" class="timeline"><b>{{n.actorEmp}} · {{time(n.createdAt)}}</b><p class="review-text">{{n.text}}</p><small>分析 {{n.analysisId.slice(0,8)}} · 来源 {{n.sourceHash.slice(0,16)}}</small></article>
 </section>
</template>
<script setup>
import {computed,onMounted,onBeforeUnmount,ref} from 'vue'
import {call} from './api.js'
const props=defineProps({lotId:String,token:String,user:Object,proposalId:String})
const question=ref(''),job=ref(null),draftText=ref(''),history=ref([]),notes=ref([]),lot=ref(null),canReview=ref(false),selected=ref(''),busy=ref(false),message=ref(''),pending=ref(null),evidenceDetails=ref(null)
const active=computed(()=>['QUEUED','RUNNING'].includes(job.value?.status))
const groups=[{key:'facts',name:'已确认事实'},{key:'hypotheses',name:'待确认假设'},{key:'actions',name:'下一步建议'},{key:'unknowns',name:'缺失信息与待核对项'}]
const key='aero-supply-analysis-pending-'+props.user.userId+'-'+props.lotId+(props.proposalId?'-'+props.proposalId:'')
try{pending.value=JSON.parse(sessionStorage.getItem(key))}catch{}
let timer,alive=true
const time=x=>x?new Date(x).toLocaleString('zh-CN',{hour12:false}):'—'
const state=x=>({QUEUED:'排队中',RUNNING:'正在采集或分析',COMPLETED:'分析完成',FAILED:'分析失败',INTERRUPTED:'执行中断'}[x]||x)
const toolName=x=>({get_supply_lot:'源批次状态',get_supply_stock_quality:'库存与检验',get_supply_impact:'预留及已发料影响',get_supply_message_evidence:'关联消息与投影',get_supply_evidence:'源批次与质量工具',get_supply_messages:'消息工具',search_supply_procedures:'供料演示规程检索',get_reallocation_proposal:'固定换批方案'}[x]||x)
const api=(path,method='GET',body)=>call(path,props.token,method,body)
function schedule(){clearTimeout(timer);if(alive&&active.value)timer=setTimeout(poll,2000)}
async function readHistory(){const data=await api('/ext/supply/lots/'+props.lotId+'/analyses');if(!alive)return;history.value=props.proposalId?data.records.filter(h=>h.proposalId===props.proposalId):data.records;notes.value=data.notes;lot.value=data.lot;canReview.value=data.canReview}
function setJob(next){if(!alive)return;const changed=job.value?.id!==next.id;job.value=next;selected.value=next.id;if(changed||!draftText.value)draftText.value=next.adoptedText||next.result?.draft||'';if(next.adoptedAt)draftText.value=next.adoptedText;schedule()}
async function readJob(id){const next=await api('/ext/supply-analyses/'+id);setJob(next)}
async function poll(){try{await readJob(job.value.id);if(!active.value)await readHistory()}catch(e){message.value=e.message;clearTimeout(timer)}}
async function refresh(){busy.value=true;try{await readHistory();if(job.value)await readJob(job.value.id);else if(history.value.length)await readJob(history.value[0].id);message.value=''}catch(e){message.value=e.message;job.value=null;history.value=[];notes.value=[];lot.value=null;clearTimeout(timer)}finally{busy.value=false}}
async function choose(){if(!selected.value)return;busy.value=true;try{await readJob(selected.value)}catch(e){message.value=e.message;job.value=null}finally{busy.value=false}}
function savePending(value){sessionStorage.setItem(key,JSON.stringify(value));pending.value=value}
function clearPending(){sessionStorage.removeItem(key);pending.value=null}
async function start(){try{savePending({action:'create',path:'/ext/supply/lots/'+props.lotId+'/analyses',body:{requestId:crypto.randomUUID(),question:question.value,...(props.proposalId?{proposalId:props.proposalId}:{})}});await retry()}catch{message.value='浏览器未能保存原请求，尚未登记分析。请检查存储后重试。'}}
async function adopt(){try{savePending({action:'adopt',path:'/ext/supply-analyses/'+job.value.id+'/adopt',body:{text:draftText.value.trim()}});await retry()}catch{message.value='浏览器未能保存原审核内容，尚未提交。请检查存储后重试。'}}
async function retry(){if(!pending.value)return;busy.value=true;const p=pending.value;try{const result=await api(p.path,'POST',p.body);if(!alive)return;clearPending();setJob(result);await readHistory();message.value=p.action==='create'?'分析已登记，可离开后从历史找回。':'跟进说明已审核保存，未执行批次或消息操作。'}catch(e){if(!alive)return;message.value=e.message;if(!e.uncertain)clearPending()}finally{busy.value=false}}
function expandEvidence(){if(evidenceDetails.value)evidenceDetails.value.open=true}
onMounted(refresh)
onBeforeUnmount(()=>{alive=false;clearTimeout(timer)})
</script>
<style scoped>
.supply-analysis{overflow-wrap:anywhere}
.supply-analysis a{color:var(--accent)}
.supply-analysis textarea{width:100%;font:inherit;padding:12px;border:1px solid var(--line);border-radius:6px}
.supply-analysis pre{white-space:pre-wrap;overflow-wrap:anywhere;font-size:11px;max-height:320px;overflow:auto;background:#eef3f2;padding:12px}
.review-text{white-space:pre-wrap}
.supply-analysis .center-actions{flex-wrap:wrap}
@media(max-width:640px){.supply-analysis{padding:12px}.supply-analysis .panel-heading{flex-wrap:wrap}.supply-analysis .center-actions select{max-width:100%;width:100%;min-width:0}.supply-analysis .badge{white-space:normal}.supply-analysis .center-actions button{max-width:100%}}
</style>
