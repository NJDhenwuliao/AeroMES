<template>
  <div>
    <KpiRow :cards="kpiCards" />

    <div class="filter-bar">
      <el-select v-model="query.statPeriod" placeholder="统计周期" style="width: 140px">
        <el-option v-for="p in periods" :key="p" :label="p" :value="p" />
      </el-select>
      <el-select v-model="query.workshop" placeholder="车间" clearable style="width: 170px">
        <el-option v-for="w in workshops" :key="w" :label="w" :value="w" />
      </el-select>
      <el-button type="primary" @click="reload">查询</el-button>
      <el-button @click="onReset">重置</el-button>
      <div class="flex-1"></div>
      <el-button v-if="canCalculate" type="primary" plain :loading="calculating" @click="onCalc">重新统计</el-button>
    </div>

    <div class="board-grid">
      <div class="panel">
        <div class="panel-head">
          <div class="panel-title">各车间合格率对比</div>
        </div>
        <div class="panel-body">
          <div ref="rateRef" class="chart chart-md"></div>
        </div>
      </div>

      <div class="panel">
        <div class="panel-head">
          <div class="panel-title">不良项帕累托图</div>
          <span class="panel-hint">Top 6 缺陷项</span>
        </div>
        <div class="panel-body">
          <div ref="paretoRef" class="chart chart-md"></div>
        </div>
      </div>
    </div>

    <DataPanel
      title="质量统计"
      :count="rows.length"
      :data="rows"
      :loading="loading"
      empty-text="暂无统计数据"
      @row-click="selectStat"
    >
      <el-table-column prop="statNo" label="统计编号" width="170" />
      <el-table-column prop="statPeriod" label="周期" width="100" align="center" />
      <el-table-column prop="workshop" label="车间" min-width="150" />
      <el-table-column prop="inQty" label="投入" width="80" align="right" />
      <el-table-column prop="okQty" label="合格" width="80" align="right" />
      <el-table-column prop="reworkQty" label="返工/返修" width="95" align="right" />
      <el-table-column prop="scrapQty" label="报废" width="80" align="right" />
      <el-table-column label="合格率" width="100" align="right">
        <template #default="{ row }">
          <span class="rate-cell">{{ rateText(row.passRate) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="一次交检合格率" width="130" align="right">
        <template #default="{ row }">{{ rateText(row.firstPassRate) }}</template>
      </el-table-column>
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="row.status === '已归档' ? 'success' : 'warning'" size="small" effect="light">
            {{ row.status }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="170" fixed="right"><template #default="{row}">
        <el-button link type="primary" @click.stop="showOriginal(row)">原始检验</el-button>
        <el-button v-if="canAudit && row.status!=='已归档'" link type="success" @click.stop="auditStat(row)">审核归档</el-button>
      </template></el-table-column>
    </DataPanel>

    <DataPanel :title="'不良项明细' + (selected ? ' · '+selected.workshop+' · '+selected.statPeriod : '')" :count="defectRows.length" :data="defectRows" empty-text="请选择一条统计记录查看缺陷分布">
      <el-table-column prop="defectCode" label="缺陷代码" width="110" />
      <el-table-column prop="defectName" label="缺陷名称" min-width="160" />
      <el-table-column prop="defectQty" label="不良数量" width="100" align="right" />
      <el-table-column label="占比" width="160">
        <template #default="{ row }">
          <el-progress :percentage="Number(row.ratio)" :stroke-width="10" />
        </template>
      </el-table-column>
    </DataPanel>
    <el-dialog v-model="originalDialog" title="统计来源 · 原始检验记录" width="1000px">
      <el-table :data="originalRows" border size="small" max-height="500">
        <el-table-column prop="inspectNo" label="检验编号" min-width="170" />
        <el-table-column prop="woNo" label="工单" min-width="170" />
        <el-table-column prop="opSeq" label="工序" width="65" />
        <el-table-column prop="inspectedQty" label="交检数" width="80" />
        <el-table-column prop="ngQty" label="不良数" width="80" />
        <el-table-column prop="result" label="结论" width="100" />
        <el-table-column prop="inspector" label="检验员" width="90" />
        <el-table-column prop="inspectTime" label="检验时间" min-width="170" />
      </el-table>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as echarts from 'echarts'
import KpiRow from '@/components/KpiRow.vue'
import DataPanel from '@/components/DataPanel.vue'
import { boardApi } from '@/api/board'
import { useUserStore } from '@/store/user'
const user=useUserStore()
const canCalculate=computed(()=>['QC','SUPERVISOR','PLANNER'].some(r=>user.hasRole(r)))
const canAudit=computed(()=>['QC','SUPERVISOR'].some(r=>user.hasRole(r)))
const selected=ref(null)
const originalDialog=ref(false)
const originalRows=ref([])
const rateText=value=>value==null?'—':`${Number(value).toFixed(2)}%`

const loading = ref(false)
const calculating = ref(false)
const rows = ref([])
const defectRows = ref([])
const otd = ref({})

const periods = Array.from({length:12},(_,i)=>{ const d=new Date(); d.setMonth(d.getMonth()-i,1);return d.toLocaleDateString('sv-SE').slice(0,7) })
const workshops = ['W01 精铸车间', 'W02 叶片车间', 'W03 机加车间', 'W04 钛合金车间', 'W05 装配车间']

const query = ref({ statPeriod: periods[0], workshop: '' })

const rateRef = ref(null)
const paretoRef = ref(null)
let charts = []

const AXIS_COLOR = '#7b8a99'
const SPLIT_COLOR = '#eef3f7'

const kpiCards = computed(() => {
  // 优先使用同周期全厂汇总；选择车间时按实际交检分母加权。
  const all=rows.value.find(x=>x.workshop==='全厂')
  const r=all?[all]:rows.value
  const sum=key=>r.reduce((s,x)=>s+Number(x[key]||0),0)
  const valid=r.length>0&&r.every(x=>x.status!=='异常待判')
  const avgPass=valid&&sum('inQty')>0?(100*sum('okQty')/sum('inQty')).toFixed(2):'—'
  const avgFirst=valid&&r.every(x=>x.firstInputQty!=null)&&sum('firstInputQty')>0?(100*sum('firstOkQty')/sum('firstInputQty')).toFixed(2):'—'
  const scrap = sum('scrapQty')
  const otdVal = otd.value.otdRate != null ? otd.value.otdRate : '—'
  return [
    { label: '交检合格率', value: avgPass, unit: '%', tone: 'green' },
    { label: '一次交检合格率', value: avgFirst, unit: '%', tone: 'blue' },
    { label: '报废数量', value: scrap, unit: '件', tone: 'red' },
    { label: '准时交付率 OTD', value: otdVal, unit: '%', tone: 'purple' }
  ]
})

async function reload() {
  loading.value = true
  try {
    const [qRes, oRes] = await Promise.all([
      boardApi.pageQualityStat({ page: 1, size: 100, ...query.value }),
      boardApi.getOtdStat({period:query.value.statPeriod,workshop:query.value.workshop}).catch(() => ({ data: {} }))
    ])
    rows.value = (qRes.data && qRes.data.records) || qRes.data || []
    otd.value = oRes.data || {}
    const all = rows.value.find(x=>x.statNo===selected.value?.statNo) || rows.value.find(x=>x.workshop==='全厂') || rows.value[0]
    selected.value=all||null
    defectRows.value=[]
    if(all) {const res=await boardApi.listDefectSummary(all.statNo);defectRows.value=res.data||[]}
  } catch (e) {
    rows.value = []
    selected.value=null
    defectRows.value=[]
    otd.value={}
  } finally {
    loading.value = false
  }
  await nextTick()
  drawAll()
}

function onReset() {
  query.value = { statPeriod: periods[0], workshop: '' }
  reload()
}

async function onCalc() {
  calculating.value = true
  try {
    await boardApi.calcQualityStat({ statPeriod: query.value.statPeriod || periods[0],workshop:query.value.workshop })
    ElMessage.success('统计已重新计算')
    reload()
  } catch (e) { /* 拦截器已提示 */ } finally {
    calculating.value = false
  }
}

function drawAll() {
  disposeAll()
  drawRate()
  drawPareto()
}
async function selectStat(row) {
  selected.value=row
  defectRows.value=[]
  try {const res=await boardApi.listDefectSummary(row.statNo);if(selected.value?.statNo===row.statNo)defectRows.value=res.data||[]}catch(e) {}
  await nextTick();drawAll()
}
async function showOriginal(row) {
  try {const res=await boardApi.qualityOriginal(row.statNo);originalRows.value=res.data||[];originalDialog.value=true}catch(e) {}
}
async function auditStat(row) {
  try {
    const {value}=await ElMessageBox.prompt('填写审核说明；异常记录应先核对原始检验。','审核归档',{inputType:'textarea',inputValidator:v=>!!v?.trim()||'请填写审核说明'})
    await boardApi.auditQuality(row.statNo,{archive:true,note:value});ElMessage.success('已审核归档');await reload()
  }catch(e) {}
}

function drawRate() {
  if (!rateRef.value) return
  const list = rows.value.filter((r) => r.workshop !== '全厂')
  const chart = echarts.init(rateRef.value)
  chart.setOption({
    grid: { left: 46, right: 20, top: 30, bottom: 28, containLabel: true },
    tooltip: { trigger: 'axis', valueFormatter: (v) => v + '%' },
    legend: { data: ['合格率', '一次交检合格率'], top: 0, right: 0, textStyle: { fontSize: 11, color: '#4a5b6d' } },
    xAxis: {
      type: 'category',
      data: list.map((r) => (r.workshop || '').split(' ')[0]),
      axisLabel: { color: AXIS_COLOR, fontSize: 11 },
      axisLine: { lineStyle: { color: SPLIT_COLOR } },
      axisTick: { show: false }
    },
    yAxis: {
      type: 'value',
      min: 0,
      max: 100,
      name: '%',
      nameTextStyle: { color: AXIS_COLOR, fontSize: 10 },
      axisLabel: { color: AXIS_COLOR, fontSize: 10 },
      splitLine: { lineStyle: { color: SPLIT_COLOR } }
    },
    series: [
      {
        name: '合格率',
        type: 'bar',
        barMaxWidth: 24,
        data: list.map(r=>r.passRate==null?null:Number(r.passRate)),
        itemStyle: { color: '#0f4c81', borderRadius: [2, 2, 0, 0] },
        label: { show: true, position: 'top', fontSize: 10, color: '#4a5b6d', formatter: '{c}%' }
      },
      {
        name: '一次交检合格率',
        type: 'bar',
        barMaxWidth: 24,
        data: list.map(r=>r.firstPassRate==null?null:Number(r.firstPassRate)),
        itemStyle: { color: '#7fb2d8', borderRadius: [2, 2, 0, 0] }
      }
    ]
  })
  charts.push(chart)
}

function drawPareto() {
  if (!paretoRef.value) return
  const d = defectRows.value.slice(0,6)
  let cum = 0
  const total = defectRows.value.reduce((s, x) => s + Number(x.defectQty || 0), 0) || 1
  const cumData = d.map((x) => {
    cum += Number(x.defectQty || 0)
    return Number(((cum * 100) / total).toFixed(1))
  })
  const chart = echarts.init(paretoRef.value)
  chart.setOption({
    grid: { left: 42, right: 46, top: 30, bottom: 40, containLabel: true },
    tooltip: { trigger: 'axis' },
    legend: { data: ['不良数量', '累计占比'], top: 0, right: 0, textStyle: { fontSize: 11, color: '#4a5b6d' } },
    xAxis: {
      type: 'category',
      data: d.map((x) => x.defectName),
      axisLabel: { color: AXIS_COLOR, fontSize: 10, interval: 0, rotate: 22 },
      axisLine: { lineStyle: { color: SPLIT_COLOR } },
      axisTick: { show: false }
    },
    yAxis: [
      {
        type: 'value',
        name: '件',
        nameTextStyle: { color: AXIS_COLOR, fontSize: 10 },
        axisLabel: { color: AXIS_COLOR, fontSize: 10 },
        splitLine: { lineStyle: { color: SPLIT_COLOR } }
      },
      {
        type: 'value',
        name: '%',
        max: 100,
        nameTextStyle: { color: AXIS_COLOR, fontSize: 10 },
        axisLabel: { color: AXIS_COLOR, fontSize: 10 },
        splitLine: { show: false }
      }
    ],
    series: [
      {
        name: '不良数量',
        type: 'bar',
        barMaxWidth: 30,
        data: d.map((x) => x.defectQty || 0),
        itemStyle: { color: '#c0392b', borderRadius: [2, 2, 0, 0] }
      },
      {
        name: '累计占比',
        type: 'line',
        yAxisIndex: 1,
        smooth: false,
        symbolSize: 6,
        data: cumData,
        lineStyle: { color: '#b26a00', width: 2 },
        itemStyle: { color: '#b26a00' }
      }
    ]
  })
  charts.push(chart)
}

function disposeAll() {
  charts.forEach((c) => c && c.dispose())
  charts = []
}
function onResize() {
  charts.forEach((c) => c && c.resize())
}

onMounted(async () => {
  await reload()
  window.addEventListener('resize', onResize)
})
onBeforeUnmount(() => {
  window.removeEventListener('resize', onResize)
  disposeAll()
})
</script>

<style scoped>
.filter-bar { display: flex; align-items: center; gap: 8px; margin-bottom: 12px; background: #fff; border: 1px solid var(--line); border-radius: 8px; padding: 10px 12px; }
.flex-1 { flex: 1; }
.board-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 14px; margin-bottom: 14px; }
.panel { background: #fff; border: 1px solid var(--line); border-radius: 8px; overflow: hidden; }
.panel-head { display: flex; align-items: center; justify-content: space-between; padding: 9px 14px; border-bottom: 1px solid var(--line); background: #fbfcfd; }
.panel-title { font-size: 13px; font-weight: 700; }
.panel-hint { font-size: 11px; color: var(--ink-3); }
.panel-body { padding: 8px 10px; }
.chart-md { height: 250px; }
.rate-cell { font-weight: 600; color: var(--green); }
@media (max-width: 1280px) { .board-grid { grid-template-columns: 1fr; } }
</style>
