<template>
  <div class="metric-result">
    <p class="metric-basis">{{basis}}</p>
    <p v-if="hasEquipment" class="metric-basis">设备按工序当前登记的编码归组。缺失编码归入「未登记」。</p>
    <div v-if="data.periods.length > 1" class="metric-table">
      <table aria-label="各月汇总">
        <thead><tr><th scope="col">月份</th><th scope="col">指标值</th><th scope="col">{{quantityLabel}}</th></tr></thead>
        <tbody><tr v-for="row in data.periods" :key="row.month">
          <th scope="row">{{row.month}}</th><td>{{measure(row)}}</td><td>{{counts(row)}}</td>
        </tr></tbody>
      </table>
    </div>
    <p v-if="!data.groups.length" class="metric-basis">当前筛选范围没有可供下钻的记录。</p>
    <div v-else class="metric-table">
      <table aria-label="指标分组">
        <thead><tr><th scope="col">{{groupHeading}}</th><th scope="col">{{metricLabel}}</th><th scope="col">{{quantityLabel}}</th>
          <template v-if="showChange">
            <th scope="col">{{data.spec.start}}</th><th scope="col">{{data.spec.end}}</th><th scope="col">末月较首月</th>
          </template>
          <th scope="col">工单</th></tr></thead>
        <tbody>
          <template v-for="(group,index) in data.groups" :key="index">
            <tr>
              <th scope="row">{{groupName(group)}}</th>
              <td>{{measure(group.total)}}</td><td>{{counts(group.total)}}</td>
              <template v-if="showChange">
                <td>{{measure(group.periods[0])}}</td><td>{{measure(group.periods.at(-1))}}</td><td>{{change(group.delta)}}</td>
              </template>
              <td><button class="quiet metric-expand" type="button" :aria-expanded="expanded===index"
                @click="expanded=expanded===index ? null : index">{{expanded===index?'收起':'查看'}} {{group.orderCount}} 单</button></td>
            </tr>
            <tr v-if="expanded===index">
              <td :colspan="showChange ? 7 : 4">
                <p v-if="group.ordersTruncated" class="metric-basis">显示前 {{group.orders.length}} 张贡献工单。</p>
                <ul class="metric-orders">
                  <li v-for="order in group.orders" :key="order.woNo">
                    <button class="quiet" type="button" @click="$emit('inspect', order.woNo, data.spec.metric)">{{order.woNo}}</button>
                    <span>{{measure(order)}} · {{counts(order)}}</span>
                    <small v-if="order.periods?.length > 1">{{order.periods.map(period=>period.month+' '+measure(period)).join(' / ')}}</small>
                  </li>
                </ul>
              </td>
            </tr>
          </template>
        </tbody>
      </table>
    </div>
    <p v-if="data.truncated" class="metric-basis">显示前 {{data.groups.length}} 组，共 {{data.groupCount}} 组。可按车间、零件或设备缩小范围。</p>
  </div>
</template>

<script setup>
import {computed,ref} from 'vue'

const props=defineProps({data:{type:Object,required:true}})
defineEmits(['inspect'])
const expanded=ref(null)
const labels={otd:'准时交付率',late_orders:'未准时完工单数',pass_rate:'检验合格率',first_pass_rate:'一次通过率',reported_qty:'工序报工量'}
const dimensions={month:'月份',workshop:'车间',part:'零件',equipment:'设备'}
const metric=computed(()=>props.data.spec.metric)
const metricLabel=computed(()=>labels[metric.value])
const rate=computed(()=>!['late_orders','reported_qty'].includes(metric.value))
const groupHeading=computed(()=>props.data.spec.dimensions.map(key=>dimensions[key]).join(' / ') || '统计范围')
const hasEquipment=computed(()=>props.data.spec.dimensions.includes('equipment') || !!props.data.spec.filters.equipment)
const showChange=computed(()=>props.data.spec.start!==props.data.spec.end && !props.data.spec.dimensions.includes('month'))
const quantityLabel=computed(()=>({
  otd:'按时完工 / 到期',late_orders:'未准时 / 到期',reported_qty:'报工记录',
  pass_rate:'合格件 / 检验件',first_pass_rate:'首检合格件 / 首检件'
})[metric.value])
const basis=computed(()=>({
  otd:'按计划完工月统计已到期工单，沿用看板对取消和赶工工单的排除口径。',
  late_orders:'沿用看板的到期范围，计入已延期完工及到期尚未完工的工单。',
  pass_rate:'按检验日期统计有效检验记录，复检计入。本统计取当前记录。',
  first_pass_rate:'按检验日期统计有效检验记录，排除复检。本统计取当前记录。',
  reported_qty:'按报工日期统计未撤销的工序报工。一个零件经过多道工序可以多次计数。'
})[metric.value])
const measure=row=>row.value==null?'无有效样本':row.value+(rate.value?'%':metric.value==='late_orders'?' 单':' 件')
const counts=row=>metric.value==='reported_qty'?row.denominator+' 笔':row.numerator+' / '+row.denominator
const change=value=>value==null?'—':(value>0?'+':'')+value+(rate.value?' 个百分点':'')
const groupName=group=>Object.values(group.dimensions).join(' / ') || props.data.scopeWorkshop || '授权范围'
</script>

<style scoped>
.metric-basis{color:#52667d;font-size:.88rem;margin:.55rem 0}
.metric-table{overflow:auto;margin:.55rem 0}
table{border-collapse:collapse;width:100%;font-size:.9rem}
th,td{text-align:left;padding:.5rem;border-bottom:1px solid #dce5ed}
thead th{background:#eff4f9}
.metric-expand{white-space:nowrap}
.metric-orders{margin:.3rem 0;padding:0;list-style:none}
.metric-orders li{display:flex;align-items:center;flex-wrap:wrap;gap:.45rem;padding:.25rem 0}
.metric-orders small{color:#52667d}
</style>
