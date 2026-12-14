<template>
  <div>
    <KpiRow :cards="kpiCards" />

    <div class="board-grid">
      <div class="panel">
        <div class="panel-head">
          <div class="panel-title">报表模板</div>
        </div>
        <div class="panel-body">
          <el-table :data="tplRows" size="small" border :row-class-name="tplRowClass" @row-click="selectTpl">
            <el-table-column prop="tplCode" label="编码" width="90" />
            <el-table-column prop="tplName" label="模板名称" min-width="150" show-overflow-tooltip />
            <el-table-column prop="periodType" label="周期" width="60" align="center" />
            <el-table-column prop="versionNo" label="版本" width="70" align="center" />
            <el-table-column label="启用" width="60" align="center">
              <template #default="{ row }">
                <el-tag :type="row.enabled ? 'success' : 'info'" size="small" effect="plain">
                  {{ row.enabled ? '是' : '否' }}
                </el-tag>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </div>

      <div class="panel">
        <div class="panel-head">
          <div class="panel-title">生成报表</div>
        </div>
        <div class="panel-body">
          <el-form :model="form" label-width="96px" size="default">
            <el-form-item label="模板">
              <el-input :value="form.tplCode" disabled placeholder="请在左侧选择模板" />
            </el-form-item>
            <el-form-item label="统计区间">
              <el-input v-model="form.statRange" placeholder="如 2026-10 或 2026-10-01~2026-10-18" />
            </el-form-item>
            <el-form-item label="导出格式">
              <el-radio-group v-model="form.fileFormat">
                <el-radio-button v-for="f in availableFormats" :key="f" :value="f">{{f}}</el-radio-button>
              </el-radio-group>
            </el-form-item>
            <el-form-item label="车间"><el-input v-model="form.workshop" placeholder="留空为权限内全部车间" /></el-form-item>
            <el-form-item label="">
              <el-button :disabled="!form.tplCode" @click="onPreview">预览取数</el-button>
              <el-button type="primary" :loading="generating" :disabled="!form.tplCode" @click="onGenerate">
                立即生成
              </el-button>
            </el-form-item>
          </el-form>
          <el-alert
            v-if="selectedTpl"
            :title="`参数定义：${selectedTpl.paramDef || '无'}`"
            type="info"
            :closable="false"
            style="margin-top: 4px"
          />
        </div>
      </div>
    </div>

    <el-dialog v-model="previewDialog" title="报表取数预览" width="700px"><p v-for="(n,key) in previewCounts" :key="key">{{key}}：{{n}} 条记录</p><p>按报工日、检验日、工作日、物料业务时间及工单计划交期分别筛选。</p></el-dialog>
    <DataPanel
      title="报表实例 / 导出历史"
      :count="instanceRows.length"
      :data="instanceRows"
      :loading="loading"
      empty-text="暂无生成记录"
    >
      <el-table-column prop="instanceNo" label="实例编号" width="170" />
      <el-table-column prop="tplCode" label="模板" width="95" />
      <el-table-column prop="statRange" label="统计区间" width="180" show-overflow-tooltip />
      <el-table-column prop="genTime" label="生成时刻" width="165" />
      <el-table-column prop="fileFormat" label="格式" width="70" align="center" />
      <el-table-column label="大小" width="90" align="right">
        <template #default="{ row }">{{ fmtSize(row.fileSize) }}</template>
      </el-table-column>
      <el-table-column prop="operator" label="触发人" width="80" />
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="statusTag(row.status)" size="small" effect="light">{{ row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="failReason" label="失败原因" min-width="160" show-overflow-tooltip />
      <el-table-column label="操作" width="140" fixed="right">
        <template #default="{ row }">
          <el-button
            v-if="['已生成','已归档'].includes(row.status)"
            link
            type="primary"
            size="small"
            @click="onDownload(row)"
          >下载</el-button>
          <el-button v-if="row.status==='已生成'" link size="small" @click="archive(row)">归档</el-button>
          <el-button
            v-if="row.status === '生成失败'"
            link
            type="warning"
            size="small"
            @click="onRetry(row)"
          >重试</el-button>
          <span v-if="!['已生成','已归档','生成失败'].includes(row.status)" class="text-muted">—</span>
        </template>
      </el-table-column>
    </DataPanel>
  </div>
</template>

<script setup>
import { computed, onMounted, onBeforeUnmount, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import KpiRow from '@/components/KpiRow.vue'
import DataPanel from '@/components/DataPanel.vue'
import { boardApi } from '@/api/board'

const loading = ref(false)
const generating = ref(false)
const tplRows = ref([])
const instanceRows = ref([])
const selectedTpl = ref(null)

const availableFormats = computed(() => (selectedTpl.value?.formats || 'PDF,XLSX,DOCX,CSV').split(','))
const form = reactive({ tplCode: '', statRange: '', fileFormat: 'PDF',workshop:'' })

const kpiCards = computed(() => {
  const ins = instanceRows.value
  const done = ins.filter((r) => ['已生成','已归档'].includes(r.status)).length
  const failed = ins.filter((r) => r.status === '生成失败').length
  const queued = ins.filter((r) => ['待生成','数据采集中','渲染中'].indexOf(r.status) >= 0).length
  return [
    { label: '报表模板', value: tplRows.value.length, unit: '个', tone: 'blue' },
    { label: '已生成', value: done, unit: '份', tone: 'green' },
    { label: '生成失败', value: failed, unit: '份', tone: 'red' },
    { label: '排队/生成中', value: queued, unit: '份', tone: 'amber' }
  ]
})

function statusTag(s) {
  return {
    已生成: 'success', 已归档: 'success', 生成失败: 'danger', 数据采集中: 'warning',
    待生成: 'info', 渲染中: 'warning'
  }[s] || 'info'
}
function tplRowClass({ row }) {
  return selectedTpl.value && selectedTpl.value.tplCode === row.tplCode ? 'row-active' : ''
}
function fmtSize(n) {
  if (!n) return '—'
  if (n < 1024) return n + ' B'
  if (n < 1024 * 1024) return (n / 1024).toFixed(1) + ' KB'
  return (n / 1024 / 1024).toFixed(2) + ' MB'
}

async function reload() {
  loading.value = true
  try {
    const [tRes, iRes] = await Promise.all([
      boardApi.pageReportTemplate({ page: 1, size: 100 }),
      boardApi.pageReportInstance({ page: 1, size: 100 })
    ])
    tplRows.value = (tRes.data && tRes.data.records) || tRes.data || []
    instanceRows.value = (iRes.data && iRes.data.records) || iRes.data || []
    if (!selectedTpl.value && tplRows.value.length) selectTpl(tplRows.value[0])
  } catch (e) {
    tplRows.value = []
    instanceRows.value = []
  } finally {
    loading.value = false
  }
}

function selectTpl(row) {
  selectedTpl.value = row
  form.tplCode = row.tplCode
  if (!form.statRange) form.statRange = new Date().toLocaleDateString('sv-SE').slice(0,7)
  form.fileFormat = (row.formats || 'PDF').split(',')[0]
}

async function onGenerate() {
  if (!form.tplCode) {
    ElMessage.warning('请先选择报表模板')
    return
  }
  if (!form.statRange) {
    ElMessage.warning('请填写统计区间')
    return
  }
  generating.value = true
  try {
    await boardApi.generateReport({ ...form })
    ElMessage.success('已提交生成任务，稍后可在下方查看')
    form.statRange = form.statRange
    reload()
  } catch (e) { /* 拦截器已提示 */ } finally {
    generating.value = false
  }
}

async function onDownload(row) {
  try {
    const blob = await boardApi.downloadReport(row.instanceNo)
    const url = URL.createObjectURL(new Blob([blob]))
    const a = document.createElement('a')
    a.href = url
    a.download = row.instanceNo + '.' + row.fileFormat.toLowerCase()
    a.click()
    URL.revokeObjectURL(url)
  } catch (e) {
    ElMessage.error('下载失败，文件可能已被清理')
  }
}

async function onRetry(row) {
  try {
    await boardApi.retryReport(row.instanceNo)
    ElMessage.success('已重新提交')
    reload()
  } catch (e) { /* 拦截器已提示 */ }
}

const previewDialog=ref(false)
const previewCounts=ref({})
async function onPreview(){try{const res=await boardApi.previewReport({...form});const names={orders:'工单',reports:'报工',inspections:'检验',labor:'工时',material:'物料流水',equipment:'设备'};previewCounts.value=Object.fromEntries(Object.entries(res.data||{}).filter(([key,v])=>Array.isArray(v)).map(([key,v])=>[names[key]||key,v.length]));previewDialog.value=true}catch(e){}}
async function archive(row){try{await boardApi.archiveReport(row.instanceNo);reload()}catch(e){}}
let timer
onMounted(()=>{reload();timer=setInterval(reload,3000)})
onBeforeUnmount(()=>clearInterval(timer))
</script>

<style scoped>
.board-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 14px; margin-bottom: 14px; }
.panel { background: #fff; border: 1px solid var(--line); border-radius: 8px; overflow: hidden; }
.panel-head { padding: 9px 14px; border-bottom: 1px solid var(--line); background: #fbfcfd; }
.panel-title { font-size: 13px; font-weight: 700; }
.panel-body { padding: 12px 14px; }
.text-muted { color: var(--ink-3); }
:deep(.row-active) { background: #eaf2fa !important; }
:deep(.el-table__row) { cursor: pointer; }
@media (max-width: 1280px) { .board-grid { grid-template-columns: 1fr; } }
</style>
