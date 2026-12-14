<template>
  <article v-if="trace.length" class="panel investigation" aria-label="调查决策轨迹">
    <div class="panel-heading"><h2>调查决策轨迹</h2><span class="badge">{{ decision?.mode==='llm'?'模型参与选证':'程序选证' }}</span></div>
    <p v-if="decision?.protocol==='INVALID_RULE_FALLBACK'" class="hint">模型选项未通过校验，按程序规则继续。</p>
    <p v-if="decision?.protocol==='UNCERTAIN_NO_AUTO_RETRY'" class="hint">模型响应未确认，按程序规则继续，未重复请求。</p>
    <ol>
      <li v-for="(step,i) in trace" :key="i">
        <div><b>{{step.label}}</b><span class="badge">{{step.outcome==='COLLECTED'?'已取证':'未取得'}}</span></div>
        <small>{{step.reason}} <a v-if="step.trigger" :href="'#'+step.trigger.id">[{{step.trigger.id}}]</a></small>
        <small v-if="step.evidence"><a :href="'#'+step.evidence.id">[{{step.evidence.id}}]</a>
          <span v-if="step.evidence.sourceLotVersion!=null"> · 源版本 {{step.evidence.sourceLotVersion}}</span> · {{time(step.evidence.collectedAt)}}
        </small>
      </li>
    </ol>
    <section v-if="review?.facts?.length">
      <h3>已核验的业务事实</h3>
      <p v-for="fact in review.facts" :key="fact.code">{{fact.text}} <a v-for="src in fact.sources" :key="src.id" :href="'#'+src.id">[{{src.id}}]</a></p>
    </section>
    <section v-if="review?.unknown?.length" class="notice">
      <h3>待核对事项</h3>
      <ul><li v-for="gap in review.unknown" :key="gap.code">{{gap.text}}</li></ul>
    </section>
    <p class="hint">{{ next }}</p>
  </article>
</template>

<script setup>
import {computed} from 'vue'
const props=defineProps({run:{type:Object,required:true}})
const trace=computed(()=>props.run.checkpoint?.investigationTrace||[])
const decision=computed(()=>props.run.checkpoint?.decision)
const review=computed(()=>props.run.report?.verificationVersion===2?props.run.report:props.run.checkpoint?.verification)
const next=computed(()=>({
  WAITING_INPUT:'下一步：原发起人选择要处理的预留。',
  WAITING_PLAN:'下一步：原发起人选择具体方案，之后仍需单独确认。',
  WAITING_CONFIRMATION:'下一步：由有权限的原发起人核对并确认执行。',
  NEEDS_REPLAN:'下一步：原发起人重新取证和试算。',
  VERIFYING:'下一步：原发起人核对原执行回执。',
  COMPLETED:review.value?.blocking?.length?'本轮已停止试算，请先核对上面的证据缺口。':'调查结果已保存，业务操作以实际回执为准。',
})[props.run.status]||'完成调查后，任务会显示下一步。')
const time=s=>s?new Date(s).toLocaleString('zh-CN',{hour12:false}):'采集时间未登记'
</script>

<style scoped>
.investigation ol{padding-left:24px}
.investigation li{margin:10px 0}
.investigation li>div{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.investigation li small{display:block;margin-top:4px;color:var(--muted)}
.investigation h3{font-size:1rem}
.investigation a{color:#075b4f}
</style>
