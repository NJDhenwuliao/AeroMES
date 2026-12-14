<template>
  <div>
    <KpiRow :cards="kpiCards" />
    <div class="filter-bar"><el-date-picker v-model="period" type="month" value-format="YYYY-MM" placeholder="月份" @change="reload" /><el-select v-model="workshop" placeholder="车间" clearable @change="reload"><el-option v-for="w in workshopOptions" :key="w" :value="w" /></el-select></div>

    <div class="board-grid">
      <div class="panel">
        <div class="panel-head">
          <div class="panel-title">工单进度（按已完工数量）</div>
          <el-button link type="primary" size="small" :loading="refreshing" @click="refresh">刷新</el-button>
        </div>
        <div class="panel-body">
          <div ref="barRef" class="chart chart-md"></div>
        </div>
      </div>

      <div class="panel">
        <div class="panel-head">
          <div class="panel-title">车间在制工单分布</div>
        </div>
        <div class="panel-body">
          <div ref="pieRef" class="chart chart-md"></div>
        </div>
      </div>

      <div class="panel">
        <div class="panel-head">
          <div class="panel-title">风险等级分布</div>
        </div>
        <div class="panel-body">
          <div ref="riskRef" class="chart chart-sm"></div>
        </div>
      </div>

      <div class="panel">
        <div class="panel-head">
          <div class="panel-title">近 3 日报工数量趋势</div>
        </div>
        <div class="panel-body">
          <div ref="lineRef" class="chart chart-sm"></div>
        </div>
      </div>
    </div>

    <DataPanel
      title="工单进度明细"
      :count="rows.length"
      :data="rows"
      :loading="loading"
      :row-class-name="riskRowClass"
    >
      <el-table-column prop="woNo" label="工单号" width="160" />
      <el-table-column prop="partNo" label="零件" width="100" />
      <el-table-column prop="workshop" label="车间" width="140" show-overflow-tooltip />
      <el-table-column label="进度" width="180">
        <template #default="{ row }">
          <el-progress :percentage="progressOf(row)" :stroke-width="12" :color="progressColor(row)" />
        </template>
      </el-table-column>
      <el-table-column label="已完工/计划" width="120" align="right">
        <template #default="{ row }">{{ row.doneQty }} / {{ row.planQty }}</template>
      </el-table-column>
      <el-table-column label="计划完工" width="110" align="center">
        <template #default="{ row }">{{ row.planEndDate }}</template>
      </el-table-column>
      <el-table-column label="风险" width="70" align="center">
        <template #default="{ row }">
          <el-tag :type="riskTag(row.riskLevel)" size="small" effect="plain">{{ row.riskLevel }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="statusTag(row.status)" size="small" effect="light">{{ row.status }}</el-tag>
        </template>
      </el-table-column>
    </DataPanel>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import * as echarts from 'echarts'
import KpiRow from '@/components/KpiRow.vue'
import DataPanel from '@/components/DataPanel.vue'
import { orderApi } from '@/api/order'
import { boardApi } from '@/api/board'

const loading = ref(false)
const refreshing = ref(false)
const rows = ref([])
const overview = ref({})
const period = ref(new Date().toLocaleDateString('sv-SE').slice(0,7))
const workshop = ref('')
const workshopOptions = ref([])
let refreshTimer

const barRef = ref(null)
const pieRef = ref(null)
const riskRef = ref(null)
const lineRef = ref(null)
let charts = []

const AXIS_COLOR = '#7b8a99'
const SPLIT_COLOR = '#eef3f7'

const kpiCards = computed(() => {
  const r = rows.value
  const total = r.length
  const running = r.filter((x) => x.status === '投产中').length
  const risk = r.filter((x) => ['红', '橙'].indexOf(x.riskLevel) >= 0).length
  const otd = overview.value.otdRate != null ? overview.value.otdRate : '—'
  return [
    { label: '工单总数', value: total, unit: '单', tone: 'blue', sub: '本月下达' },
    { label: '在制工单', value: running, unit: '单', tone: 'green', sub: '正在加工' },
    { label: '中高风险', value: risk, unit: '单', tone: 'red', sub: '需关注' },
    { label: '准时交付率', value: otd, unit: '%', tone: 'purple', sub: 'OTD 本月累计' }
  ]
})

function progressOf(row) {
  if (!row.planQty) return 0
  return Math.min(100, Math.round(((row.doneQty || 0) * 100) / row.planQty))
}
function progressColor(row) {
  if (row.riskLevel === '红') return '#c0392b'
  if (row.riskLevel === '橙') return '#e07b00'
  if (progressOf(row) >= 100) return '#12876f'
  return '#0f4c81'
}
function riskTag(l) {
  return { 绿: 'success', 黄: 'warning', 橙: 'warning', 红: 'danger' }[l] || 'info'
}
function statusTag(s) {
  return {
    待开工: 'info', 已派工: 'primary', 加工中: 'success',
    待检验: 'warning', 已完工: 'success', 已挂起: 'danger', 已终止: 'info'
  }[s] || 'info'
}
function riskRowClass({ row }) {
  if (row.riskLevel === '红') return 'row-risk-red'
  if (row.riskLevel === '橙') return 'row-risk-orange'
  return ''
}

function baseGrid() {
  return { left: 46, right: 18, top: 26, bottom: 30, containLabel: true }
}

function renderBar() {
  if (!barRef.value) return
  const list = rows.value.filter((r) => r.status !== '已终止')
  const chart = echarts.init(barRef.value)
  chart.setOption({
    grid: { ...baseGrid(), bottom: 52 },
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    xAxis: {
      type: 'category',
      data: list.map((r) => r.woNo.replace('WO-2026-', '')),
      axisLabel: { color: AXIS_COLOR, fontSize: 10, rotate: 38 },
      axisLine: { lineStyle: { color: SPLIT_COLOR } },
      axisTick: { show: false }
    },
    yAxis: {
      type: 'value',
      name: '件',
      nameTextStyle: { color: AXIS_COLOR, fontSize: 10 },
      axisLabel: { color: AXIS_COLOR, fontSize: 10 },
      splitLine: { lineStyle: { color: SPLIT_COLOR } }
    },
    legend: { data: ['已完工', '计划'], right: 0, top: 0, textStyle: { fontSize: 11, color: '#4a5b6d' } },
    series: [
      {
        name: '已完工',
        type: 'bar',
        barMaxWidth: 26,
        data: list.map((r) => r.doneQty || 0),
        itemStyle: { color: '#0f4c81', borderRadius: [2, 2, 0, 0] }
      },
      {
        name: '计划',
        type: 'bar',
        barMaxWidth: 26,
        data: list.map((r) => r.planQty || 0),
        itemStyle: { color: '#cfe0ef', borderRadius: [2, 2, 0, 0] }
      }
    ]
  })
  charts.push(chart)
}

function renderPie() {
  if (!pieRef.value) return
  const map = {}
  rows.value
    .filter((r) => ['已下达', '投产中', '暂停'].indexOf(r.status) >= 0)
    .forEach((r) => {
      const k = r.workshop || '未分配'
      map[k] = (map[k] || 0) + 1
    })
  const data = Object.keys(map).map((k) => ({ name: k, value: map[k] }))
  const chart = echarts.init(pieRef.value)
  chart.setOption({
    tooltip: { trigger: 'item', formatter: '{b}<br/>{c} 单 ({d}%)' },
    legend: { orient: 'vertical', right: 8, top: 'center', textStyle: { fontSize: 11, color: '#4a5b6d' } },
    series: [
      {
        type: 'pie',
        radius: ['42%', '68%'],
        center: ['38%', '52%'],
        avoidLabelOverlap: true,
        label: { show: false },
        data,
        itemStyle: { borderColor: '#fff', borderWidth: 2 }
      }
    ],
    color: ['#0f4c81', '#1e6fbf', '#12876f', '#b26a00', '#5b4a9e', '#c0392b']
  })
  charts.push(chart)
}

function renderRisk() {
  if (!riskRef.value) return
  const levels = ['绿', '黄', '橙', '红']
  const counts = levels.map((l) => rows.value.filter((r) => r.riskLevel === l).length)
  const chart = echarts.init(riskRef.value)
  chart.setOption({
    grid: { ...baseGrid(), left: 34, bottom: 26 },
    tooltip: { trigger: 'axis' },
    xAxis: {
      type: 'category',
      data: levels,
      axisLabel: { color: AXIS_COLOR, fontSize: 11 },
      axisLine: { lineStyle: { color: SPLIT_COLOR } },
      axisTick: { show: false }
    },
    yAxis: {
      type: 'value',
      minInterval: 1,
      axisLabel: { color: AXIS_COLOR, fontSize: 10 },
      splitLine: { lineStyle: { color: SPLIT_COLOR } }
    },
    series: [
      {
        type: 'bar',
        barMaxWidth: 44,
        data: [
          { value: counts[0], itemStyle: { color: '#12876f' } },
          { value: counts[1], itemStyle: { color: '#d4a017' } },
          { value: counts[2], itemStyle: { color: '#e07b00' } },
          { value: counts[3], itemStyle: { color: '#c0392b' } }
        ],
        label: { show: true, position: 'top', fontSize: 11, color: '#4a5b6d' }
      }
    ]
  })
  charts.push(chart)
}

function renderLine() {
  if (!lineRef.value) return
  const chart = echarts.init(lineRef.value)
  chart.setOption({
    grid: { ...baseGrid(), left: 38, bottom: 26 },
    tooltip: { trigger: 'axis' },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      data: trendLabels.value,
      axisLabel: { color: AXIS_COLOR, fontSize: 11 },
      axisLine: { lineStyle: { color: SPLIT_COLOR } },
      axisTick: { show: false }
    },
    yAxis: {
      type: 'value',
      minInterval: 1,
      axisLabel: { color: AXIS_COLOR, fontSize: 10 },
      splitLine: { lineStyle: { color: SPLIT_COLOR } }
    },
    series: [
      {
        type: 'line',
        smooth: true,
        symbolSize: 7,
        data: trendData.value,
        lineStyle: { width: 2.5, color: '#1e6fbf' },
        itemStyle: { color: '#1e6fbf' },
        areaStyle: {
          color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: 'rgba(30,111,191,.28)' },
            { offset: 1, color: 'rgba(30,111,191,.02)' }
          ])
        }
      }
    ]
  })
  charts.push(chart)
}

const trendData = ref([])
const trendLabels = ref([])

async function reload() {
  loading.value = true
  try {
    const res = await boardApi.getBoardData('BV-01', {period:period.value,workshop:workshop.value})
    rows.value = res.data?.orders || []
    trendData.value = (res.data?.trend || []).map(t=>t.qty)
    trendLabels.value = (res.data?.trend || []).map(t=>t.date.slice(5))
    if(!workshop.value) workshopOptions.value = Object.keys(res.data?.workshops || {})
  } catch (e) {
    rows.value = []
  } finally {
    loading.value = false
  }
  try {
    const ov = await boardApi.getOverviewKpi({period:period.value,workshop:workshop.value})
    overview.value = ov.data || {}
  } catch (e) {
    overview.value = {}
  }
  await nextTick()
  drawAll()
}

function drawAll() {
  disposeAll()
  renderBar()
  renderPie()
  renderRisk()
  renderLine()
}

function disposeAll() {
  charts.forEach((c) => c && c.dispose())
  charts = []
}

async function refresh() {
  refreshing.value = true
  try {
    await boardApi.refreshBoard('BV-01')
    await reload()
    const res = await boardApi.scanDelayAlert({})
    const skipped = res.data?.skippedOrders || []
    if (skipped.length) ElMessage.warning({ message: `看板已刷新；${skipped.map(o => `${o.woNo}：${o.reason}`).join('；')}`, duration: 10000, showClose: true })
    else ElMessage.success('看板已刷新，延期预警已重新扫描')
  } catch (e) {
    /* 拦截器已提示 */
  } finally {
    refreshing.value = false
  }
}

function onResize() {
  charts.forEach((c) => c && c.resize())
}

onMounted(async () => {
  await reload()
  refreshTimer=setInterval(reload,2000)
  window.addEventListener('resize', onResize)
})

onBeforeUnmount(() => {
  clearInterval(refreshTimer)
  window.removeEventListener('resize', onResize)
  disposeAll()
})
</script>

<style scoped>
 .filter-bar { display: flex; align-items: center; gap: 12px; margin-bottom: 12px; }
 .filter-bar .el-select { width: 240px; }
.board-grid {
  display: grid;
  grid-template-columns: 1.35fr 1fr;
  gap: 14px;
  margin-bottom: 14px;
}
.board-grid .panel:nth-child(3),
.board-grid .panel:nth-child(4) {
  margin-top: 0;
}
.panel {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 8px;
  overflow: hidden;
}
.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 9px 14px;
  border-bottom: 1px solid var(--line);
  background: #fbfcfd;
}
.panel-title {
  font-size: 13px;
  font-weight: 700;
  color: var(--ink);
}
.panel-body {
  padding: 8px 10px;
}
.chart-md { height: 240px; }
.chart-sm { height: 190px; }
@media (max-width: 1280px) {
  .board-grid { grid-template-columns: 1fr; }
}
</style>
