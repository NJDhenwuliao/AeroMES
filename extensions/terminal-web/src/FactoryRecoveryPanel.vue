<template>
  <section class="recovery-panel" aria-label="交付试算">
    <header>
      <h3>{{runId ? '换批后复查' : '交付试算'}}</h3>
      <p class="muted">比较现有派工与调整方案。请按北京时间填写窗口。</p>
    </header>
    <form @submit.prevent="compare">
      <div class="recovery-fields">
        <label>试算起点<input v-model="draft.start" type="datetime-local" required></label>
        <label>检验开始<input v-model="draft.inspectionStart" type="datetime-local" :required="!!draft.inspectionEnd || !!draft.inspectionMinutes"></label>
        <label>检验结束<input v-model="draft.inspectionEnd" type="datetime-local" :required="!!draft.inspectionStart || !!draft.inspectionMinutes"></label>
        <label>每道工序检验分钟数<input v-model.number="draft.inspectionMinutes" type="number" min="1" max="480"
          :required="!!draft.inspectionStart || !!draft.inspectionEnd"></label>
      </div>
      <details :open="showAdjustments" @toggle="showAdjustments=$event.target.open">
        <summary>填写调整方案</summary>
        <p class="muted">追加派工代表已由现场核对、可覆盖剩余加工量的人员窗口。替代设备须匹配待开工工序的设备类型。</p>
        <div class="recovery-fields">
          <label>假设课程领料齐套时间<input v-model="draft.materialReadyAt" type="datetime-local"></label>
          <label>假设扩展仓供料恢复时间<input v-model="draft.extensionReadyAt" type="datetime-local"></label>
          <label>追加派工的工序号<input v-model.number="draft.extraOperation" type="number" min="1" :required="!!draft.extraStart || !!draft.extraEnd"></label>
          <label>追加派工开始<input v-model="draft.extraStart" type="datetime-local" :required="!!draft.extraOperation || !!draft.extraEnd"></label>
          <label>追加派工结束<input v-model="draft.extraEnd" type="datetime-local" :required="!!draft.extraOperation || !!draft.extraStart"></label>
          <label>替代设备的工序号<input v-model.number="draft.equipmentOperation" type="number" min="1" :required="!!draft.alternativeEquipment"></label>
          <label>替代设备编码<input v-model.trim="draft.alternativeEquipment" maxlength="60" pattern="[A-Za-z0-9_-]+" :required="!!draft.equipmentOperation"></label>
        </div>
      </details>
      <button class="primary" type="submit" :disabled="busy">{{busy ? '正在读取现场数据…' : '读取当前数据并试算'}}</button>
    </form>
    <p v-if="notice" class="notice" role="alert">{{notice}}</p>
    <div v-if="result" aria-label="交付试算结果" aria-live="polite">
      <p class="muted">工单 {{result.workOrder}} · 计划完工日 {{result.dueDate || '未登记'}} · 取数 {{format(result.collectedAt)}}</p>
      <p v-if="changed" class="notice">条件已修改。下方为上一轮结果，请重新试算。</p>
      <p>课程领料 · {{courseLabels[result.courseMaterial]}}<span v-if="result.courseShortages.length">（{{result.courseShortages.map(item=>item.material+' 缺 '+item.remaining).join('、')}}）</span></p>
      <p>扩展供料 · {{supplyLabels[result.extensionMaterial]}}<span v-if="result.extensionRisks.length">（{{result.extensionRisks.length}} 条可见风险）</span></p>
      <p v-if="result.receipt">换批回执已核对。承接预留当前状态为 {{reservationLabels[result.receipt.status] || result.receipt.status}}。
        <RouterLink :to="'/supply?reservation='+result.receipt.reservation">查看承接预留</RouterLink>
      </p>
      <div class="recovery-compare">
        <article v-for="[label,plan] in comparisons" :key="label">
          <h4>{{label}}</h4>
          <p v-if="plan.finish"><strong>{{format(plan.finish)}}</strong> · {{plan.meetsDueDate===true?'按假设可在计划日内完工':plan.meetsDueDate===false?'按假设超过计划完工日':'待核对计划完工日'}}</p>
          <p v-else><strong>{{plan.blockedAt ? '工序 '+plan.blockedAt : '暂无法给出完工时间'}}</strong> · {{plan.reason}}</p>
          <ol v-if="plan.steps.length" class="recovery-steps">
            <li v-for="step in plan.steps" :key="step.sequence+step.phase">
              <span>{{step.sequence}} · {{step.name}} · {{step.phase}}</span>
              <small>{{format(step.start)}} 至 {{format(step.end)}}</small>
            </li>
          </ol>
        </article>
      </div>
      <p v-if="result.minutesRecovered!=null"><strong>{{result.minutesRecovered > 0 ? '预计追回 '+result.minutesRecovered+' 分钟'
        : result.minutesRecovered < 0 ? '调整后预计延后 '+Math.abs(result.minutesRecovered)+' 分钟' : '两方案完工时间相同'}}</strong></p>
      <details v-if="result.operations?.length">
        <summary>工序与资源核验明细</summary>
        <ul>
          <li v-for="op in result.operations" :key="op.sequence">{{op.sequence}} · {{op.name}} · {{op.status}} · 版本 {{op.revision ?? '未登记'}}
            <span v-if="op.minutes>0"> · 加工 {{op.minutes}} 分钟</span>
            <span v-if="op.equipment"> · {{op.equipment}}</span>
            <span v-if="op.tooling"> · {{op.tooling}}</span>
            <small v-for="window in op.staff" :key="window.start+window.end"> {{format(window.start)}} 至 {{format(window.end)}}</small>
            <div v-if="op.alternativeEquipment?.length" class="recovery-alternatives">
              <button v-for="code in op.alternativeEquipment" :key="code" class="quiet" type="button"
                :disabled="busy" @click="chooseEquipment(op.sequence,code)">选用 {{code}} 试算</button>
            </div>
          </li>
        </ul>
        <ul v-if="result.resourceChecks?.length">
          <li v-for="(check,index) in result.resourceChecks" :key="index">{{check.kind}} {{check.code}} · {{format(check.start)}} 至 {{format(check.end)}} · {{check.reason || (check.free?'该窗口未查到冲突':'该窗口受限')}}</li>
        </ul>
      </details>
    </div>
  </section>
</template>

<script setup>
import {computed,reactive,ref} from 'vue'
import {call} from './api.js'

const props=defineProps({workOrder:{type:String,required:true},token:{type:String,required:true},runId:{type:String,default:''}})
const now=new Date()
const clock=new Date(Math.ceil(now.getTime()/60000)*60000)
const beijingTime=new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Shanghai',dateStyle:'short',timeStyle:'short'})
const draft=reactive({start:beijingTime.format(clock).replace(' ','T'),inspectionStart:'',inspectionEnd:'',
  inspectionMinutes:'',materialReadyAt:'',extensionReadyAt:'',extraOperation:'',extraStart:'',extraEnd:'',equipmentOperation:'',alternativeEquipment:''})
const result=ref(null),busy=ref(false),notice=ref(''),submitted=ref('')
const showAdjustments=ref(false)
const changed=computed(()=>result.value && submitted.value!==JSON.stringify(draft))
const comparisons=computed(()=>result.value ? [['现有条件',result.value.baseline],['调整方案',result.value.scenario]] : [])
const courseLabels={READY:'领料已齐套',NO_RECORD:'未查到领料清单',NOT_READY:'领料条件待满足'}
const supplyLabels={VISIBLE_RISK:'有待处理风险',NO_VISIBLE_RISK:'当前未查到可见缺口',UNAVAILABLE:'当前无法核对'}
const reservationLabels={COMMITTED:'正式预留',HELD:'临时占用',CLOSED:'已完成',CANCELLED:'已撤销',REPLACED:'已换批'}
const format=text=>text?.replace('T',' ').slice(0,16) || '—'

function chooseEquipment(sequence,code){
  draft.equipmentOperation=sequence
  draft.alternativeEquipment=code
  showAdjustments.value=true
}

async function compare(){
  if(busy.value)return
  busy.value=true
  notice.value=''
  const signature=JSON.stringify(draft)
  const body={workOrder:props.workOrder,...Object.fromEntries(Object.entries(draft).filter(([,value])=>value!==''))}
  if(props.runId)body.supplyRun=props.runId
  try{
    result.value=await call('/ext/factory-recovery',props.token,'POST',body)
    submitted.value=signature
  }catch(error){
    result.value=null
    notice.value=error.message
  }finally{busy.value=false}
}
</script>

<style scoped>
.recovery-panel{margin:1rem 0;padding:.85rem;border:1px solid #dce5ed;border-radius:.55rem}
h3,h4{margin:.2rem 0}
.recovery-panel details{margin:.75rem 0}
.recovery-panel summary{cursor:pointer;font-weight:600}
.recovery-fields,.recovery-compare{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:.6rem}
.recovery-fields label{min-width:0}
.recovery-fields input{width:100%;min-width:0;box-sizing:border-box}
.recovery-compare article{padding:.65rem;border:1px solid #dce5ed;border-radius:.45rem;overflow-wrap:anywhere}
.recovery-steps{padding-left:1.35rem;margin:0}
.recovery-steps small{display:block;color:#52667d}
.recovery-alternatives{display:flex;flex-wrap:wrap;gap:.35rem;margin:.3rem 0 .6rem}
@media(max-width:700px){.recovery-compare,.recovery-fields{grid-template-columns:minmax(0,1fr)}}
</style>
