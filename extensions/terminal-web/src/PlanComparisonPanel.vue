<template>
 <article class="panel plan-comparison" aria-label="换批方案比较">
  <div class="panel-heading"><h2>同一快照，比较换批取舍</h2><span class="badge">{{comparison.distinctAllocations || 0}} 种不同分配结果</span></div>
  <p class="hint">工单 {{comparison.options?.[0]?.sourceSnapshot?.woNo}} · {{comparison.materialCode}} / {{comparison.warehouseCode}} · 比较时间 {{time(comparison.createdAt)}} · 共同有效至 {{time(comparison.expiresAt)}}</p>
  <p class="notice">试算尚未占用目标库存。每个方案都承接所选预留全部未发数量，已发来源和质量冻结分别保留。</p>
  <template v-if="advice"><div class="comparison-advice"><b>{{advice.mode==='llm'?'Agent 比较建议':'规则比较建议'}} · {{goal(advice.objective)}}</b><p>{{advice.summary}}</p><p class="hint">{{advice.equivalenceNotice}}</p><p v-if="advice.protocol==='INVALID_RULE_FALLBACK'" class="hint">模型建议未通过策略或指标校验，当前展示规则建议。</p><p v-if="advice.protocol==='UNCERTAIN_NO_AUTO_RETRY'" class="hint">模型响应未确认，未重复该请求；当前展示规则建议。</p></div></template>
  <p v-if="pending" class="notice">方案选择结果待核对，原内容已保存。<button class="secondary" @click="send" :disabled="busy">按原内容核对选择</button></p><p v-if="notice" class="notice" role="status">{{notice}}</p>
  <div class="option-grid">
   <section v-for="option in comparison.options" :key="option.id" class="option-card" :class="selected===option.handle?'chosen':''">
    <div class="panel-heading"><h3>{{strategy(option.strategy)}}</h3><span v-if="advice?.recommendedStrategy===option.strategy" class="badge">{{advice.mode==='llm'?'Agent建议':'规则建议'}}</span></div>
    <p class="hint">{{description(option.strategy)}}</p><p class="badge">{{chosenProposal===option.id && run.status==='COMPLETED'?'已确认执行':expired?'比较已过期':status(option.effectiveStatus)}}</p>
    <dl class="comparison-metrics"><dt>整笔未发数量</dt><dd>{{option.metrics.quantity}} {{unit}}</dd><dt>保留原健康占用</dt><dd>{{option.metrics.keptQty}} {{unit}}</dd><dt>需要调整量</dt><dd>{{option.metrics.movedQty}} {{unit}}</dd><dt>承接批次数</dt><dd>{{option.metrics.targetCount}}</dd><dt>最近有效日期</dt><dd>{{option.metrics.earliestExpiresOn || '未设置'}}</dd><dt>7日内到期分配量</dt><dd>{{option.metrics.expiringQty7Days}} {{unit}}</dd></dl>
    <p v-if="option.blockReason" class="notice">{{option.blockReason}}<span v-if="option.blockCode==='STOCK_SHORTAGE'"> · 缺口 {{option.shortageQty}} {{unit}}</span></p>
    <p v-if="equivalent(option)" class="hint">与“{{strategy(equivalent(option).strategy)}}”分配结果相同。</p>
    <details><summary>核对 {{option.lines.length}} 个目标批次</summary><div v-for="line in option.lines" :key="line.id" class="comparison-line"><b>{{line.supplierLot}}</b><p>{{line.quantity}} {{unit}} · 原占用保留 {{line.keptQty}} {{unit}}</p><p class="hint">{{line.location}} · {{line.expiresOn || '未设有效期'}} · {{line.selectionReason}}</p></div></details>
    <label v-if="run.status==='WAITING_PLAN' && writer" class="choose-option"><input type="radio" name="strategy-option" :value="option.handle" v-model="selected" :disabled="busy || disabled || !!pending || expired || option.effectiveStatus!=='READY'">选择“{{strategy(option.strategy)}}”方案</label>
    <p v-if="chosenProposal===option.id" class="notice">已选择此具体方案。{{run.status==='COMPLETED'?'执行结果见回执。':'请在下方核对原因并确认执行。'}}</p>
   </section>
  </div>
  <button v-if="run.status==='WAITING_PLAN' && writer" class="primary" @click="choose" :disabled="busy || disabled || !!pending || !selected || expired">{{expired?'比较已过期，请重新取证':'采用所选方案，进入执行确认'}}</button>
  <p class="hint">选择方案不会执行库存。选择后如需更换策略，请重新比较，旧方案不再沿用。</p><p v-for="text in advice?.limitations || comparison.limits" :key="text" class="hint">{{text}}</p>
 </article>
</template>
<script setup>
import {computed,onMounted,onBeforeUnmount,ref} from 'vue'
import {call} from './api.js'
const props=defineProps({run:Object,token:String,user:Object,disabled:Boolean}),emit=defineEmits(['changed','pending'])
const comparison=computed(()=>props.run.checkpoint?.comparison),advice=computed(()=>props.run.checkpoint?.comparisonAdvice)
const unit=computed(()=>comparison.value.options?.[0]?.sourceSnapshot?.unit||'')
const writer=computed(()=>props.user.roles.some(r=>['ADMIN','PLANNER','TEAM_LEADER'].includes(r)))
const chosenProposal=computed(()=>props.run.actions?.find(a=>a.generation===props.run.generation)?.proposalId)
const selected=ref(''),notice=ref(''),pending=ref(null),busy=ref(false),now=ref(Date.now()),expired=computed(()=>new Date(comparison.value.expiresAt).getTime()<=now.value)
const key='aero-plan-selection-'+props.user.userId+'-'+props.run.id+'-'+props.run.generation
const strategy=s=>({KEEP_THEN_FEFO:'保留健康占用',FEFO_ALL:'按有效期重排',MIN_LOTS:'减少目标批次'}[s]||s)
const description=s=>({KEEP_THEN_FEFO:'先保留原健康批次占用，再按FEFO补足；批次数可能较多。',FEFO_ALL:'全部未发量按FEFO重新分配，可能调整健康占用。',MIN_LOTS:'按当前可用量优先减少承接批次数，可能选择更晚到期批次。'}[s]||'')
const goal=s=>({PRESERVE_HOLDINGS:'优先减少占用调整',EARLY_EXPIRY:'优先较早到期材料',FEWER_LOTS:'优先减少批次数',BALANCED:'默认保留健康占用'}[s]||s)
const status=s=>({READY:'试算可选，执行前再核对',BLOCKED:'条件不足',EXPIRED:'已过期',STALE:'依据已变化',APPLIED:'已执行',CANCELLED:'已放弃'}[s]||s)
const time=s=>s?new Date(s).toLocaleString('zh-CN',{hour12:false}):'—'
function equivalent(option){return comparison.value.options.find(o=>o.id!==option.id&&o.allocationHash===option.allocationHash)}
function persist(p){if(p)sessionStorage.setItem(key,JSON.stringify(p));else sessionStorage.removeItem(key);pending.value=p;emit('pending',!!p)}
let alive=true,timer
async function choose(){const option=comparison.value.options.find(o=>o.handle===selected.value);if(!option||expired.value||option.effectiveStatus!=='READY')return;try{persist({requestId:crypto.randomUUID(),version:props.run.version,handle:option.handle,planHash:option.planHash})}catch{notice.value='无法保存原选择，尚未提交';return}await send()}
async function send(){if(!pending.value)return;busy.value=true;try{const run=await call('/ext/agent-runs/'+props.run.id+'/select-plan',props.token,'POST',pending.value);if(!alive)return;persist(null);notice.value='具体方案已选定，尚未执行库存事务。';emit('changed',run)}catch(e){notice.value=e.message;if(!e.uncertain&&e.code!=='AUTH')persist(null)}finally{busy.value=false}}
onMounted(()=>{try{pending.value=JSON.parse(sessionStorage.getItem(key))}catch{}emit('pending',!!pending.value);timer=setInterval(()=>now.value=Date.now(),1000)})
onBeforeUnmount(()=>{alive=false;clearInterval(timer);emit('pending',false)})
</script>
<style scoped>
.plan-comparison{min-width:0;overflow-wrap:anywhere}.plan-comparison h2{font-size:19px}.option-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:12px;margin:20px 0}.option-card{padding:16px;border:1px solid var(--line);border-radius:10px;min-width:0;background:#fff}.option-card.chosen{border-color:#28756b;background:#f1f8f4}.option-card h3{font-size:16px}.comparison-metrics{display:grid;grid-template-columns:minmax(0,1fr) auto;gap:10px 8px;font-size:13px}.comparison-metrics dt{color:var(--muted)}.comparison-metrics dd{margin:0;font-weight:600;overflow-wrap:anywhere}.comparison-advice{padding:16px;background:#f0f6f3;border-left:3px solid #28756b}.choose-option{display:flex;gap:8px;align-items:flex-start;padding-top:14px}.choose-option input{width:auto;flex-shrink:0}.comparison-line{padding:12px 0;border-top:1px solid var(--line)}.comparison-line p{margin:7px 0}.option-card details{margin-top:16px}.option-card summary{cursor:pointer}.plan-comparison .badge{white-space:normal;font-size:11px}.option-card .panel-heading{flex-wrap:wrap}@media(max-width:1150px){.option-grid{grid-template-columns:minmax(0,1fr)}}
</style>
