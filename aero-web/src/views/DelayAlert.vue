<template>
  <div>
    <KpiRow :cards="kpiCards" />

    <div class="filter-bar">
      <el-select v-model="query.alertLevel" placeholder="预警等级" clearable style="width: 120px">
        <el-option v-for="l in ['绿', '黄', '橙', '红']" :key="l" :label="l" :value="l" />
      </el-select>
      <el-select v-model="query.status" placeholder="处理状态" clearable style="width: 130px">
        <el-option v-for="s in ['已生成','已推送','已处理','已解除']" :key="s" :label="s" :value="s" />
      </el-select>
      <el-button type="primary" @click="reload">查询</el-button>
      <el-button @click="onReset">重置</el-button>
      <div class="flex-1"></div>
      <el-button v-if="canPlan" type="warning" plain :loading="scanning" @click="onScan">重新扫描预警</el-button>
    </div>

    <DataPanel
      title="延期预警"
      :count="rows.length"
      :data="rows"
      :loading="loading"
      :row-class-name="levelRowClass"
      empty-text="当前没有延期预警"
    >
      <el-table-column prop="alertNo" label="预警编号" width="165" fixed />
      <el-table-column prop="woNo" label="工单号" width="160" />
      <el-table-column prop="partName" label="零件" min-width="140" show-overflow-tooltip />
      <el-table-column label="等级" width="70" align="center">
        <template #default="{ row }">
          <span class="level-badge" :class="'lv-' + levelKey(row.alertLevel)">{{ row.alertLevel }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="planEnd" label="计划完工" width="105" align="center" />
      <el-table-column prop="forecastEnd" label="预测完工" width="105" align="center" />
      <el-table-column label="延期" width="75" align="right">
        <template #default="{ row }">
          <span :class="{ 'text-red': row.delayDays > 0 }">{{ row.delayDays }} 天</span>
        </template>
      </el-table-column>
      <el-table-column prop="causeCategory" label="归因" width="120" show-overflow-tooltip />
      <el-table-column prop="owner" label="责任人" width="80" />
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="statusTag(row.status)" size="small" effect="light">{{ row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="220" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="openDetail(row)">详情</el-button>
          <el-button v-if="canPlan && row.status!=='已解除'" link type="primary" @click="registerReason(row)">归因</el-button>
          <el-button
            v-if="canPlan && row.status !== '已解除'"
            link
            type="success"
            size="small"
            @click="openExpedite(row)"
          >制定赶工</el-button>
          <el-button v-if="canApprove && row.status!=='已解除'" link type="warning" @click="closeAlert(row)">解除</el-button>
        </template>
      </el-table-column>
    </DataPanel>

    <DataPanel title="赶工措施" :count="measureRows.length" :data="measureRows" empty-text="暂无赶工措施">
      <el-table-column prop="measureNo" label="措施编号" width="150" />
      <el-table-column prop="woNo" label="工单" width="160" />
      <el-table-column prop="expediteLevel" label="等级" width="80" align="center" />
      <el-table-column prop="measureDesc" label="措施内容" min-width="260" show-overflow-tooltip />
      <el-table-column prop="extraShift" label="追加班次" width="90" align="center" />
      <el-table-column prop="recoverDays" label="追回天数" width="85" align="right" />
      <el-table-column prop="extraCost" label="额外成本" width="105" align="right" />
      <el-table-column prop="owner" label="责任人" width="80" />
      <el-table-column label="审批" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="approveTag(row.approveStatus)" size="small" effect="light">{{ row.approveStatus }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="150" fixed="right">
        <template #default="{ row }">
          <el-button
            v-if="canApprove && row.approveStatus === '待审批'"
            link
            type="success"
            size="small"
            @click="onApprove(row)"
          >批准</el-button>
          <el-button v-if="canApprove && row.approveStatus==='待审批'" link type="danger" @click="rejectPlan(row)">驳回</el-button>
          <el-button v-if="canApprove && row.approveStatus==='已批准'" link type="warning" @click="cancelPlan(row)">取消赶工</el-button>
        </template>
      </el-table-column>
    </DataPanel>

    <!-- 预警详情 -->
    <el-drawer v-model="drawer" title="延期预警详情" size="560px">
      <template v-if="current">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="预警编号">{{ current.alertNo }}</el-descriptions-item>
          <el-descriptions-item label="工单号">{{ current.woNo }}</el-descriptions-item>
          <el-descriptions-item label="零件">{{ current.partName }}</el-descriptions-item>
          <el-descriptions-item label="预警等级">{{ current.alertLevel }}</el-descriptions-item>
          <el-descriptions-item label="计划完工">{{ current.planEnd }}</el-descriptions-item>
          <el-descriptions-item label="预测完工">{{ current.forecastEnd }}</el-descriptions-item>
          <el-descriptions-item label="延期天数">{{ current.delayDays }} 天</el-descriptions-item>
          <el-descriptions-item label="当前进度">{{ current.progressPct }}%</el-descriptions-item>
          <el-descriptions-item label="剩余工序">{{ current.remainOps }}</el-descriptions-item>
          <el-descriptions-item label="责任人">{{ current.owner }}</el-descriptions-item>
          <el-descriptions-item label="归因类别">{{ current.causeCategory }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ current.status }}</el-descriptions-item>
          <el-descriptions-item label="延期原因" :span="2">{{ current.delayReason || '—' }}</el-descriptions-item>
          <el-descriptions-item label="预测依据" :span="2">{{ current.forecastBasis || '—' }}</el-descriptions-item>
        </el-descriptions>

        <div class="drawer-title">关联赶工措施</div>
        <el-table :data="relatedMeasures" size="small" border empty-text="尚未制定">
          <el-table-column prop="measureNo" label="措施编号" width="140" />
          <el-table-column prop="expediteLevel" label="等级" width="70" align="center" />
          <el-table-column prop="recoverDays" label="追回" width="70" align="right" />
          <el-table-column prop="approveStatus" label="审批" width="80" align="center" />
        </el-table>
      </template>
    </el-drawer>

    <!-- 制定赶工 -->
    <el-dialog v-model="expediteDialog" title="制定赶工措施" width="640px">
      <el-alert
        v-if="current"
        :title="`${current.woNo} · ${current.partName} · 延期 ${current.delayDays} 天 · 等级 ${current.alertLevel}`"
        type="warning"
        :closable="false"
        show-icon
        style="margin-bottom: 14px"
      />
      <el-form :model="form" :rules="formRules" ref="formRef" label-width="110px">
        <div class="form-grid">
          <el-form-item label="赶工等级" prop="expediteLevel">
            <el-select v-model="form.expediteLevel" style="width: 100%">
              <el-option v-for="l in ['Ⅰ级', 'Ⅱ级', 'Ⅲ级']" :key="l" :label="l" :value="l" />
            </el-select>
          </el-form-item>
          <el-form-item label="追加班次">
            <el-select v-model="form.extraShift" style="width: 100%">
              <el-option v-for="s in ['白班加班', '夜班', '两班', '三班']" :key="s" :label="s" :value="s" />
            </el-select>
          </el-form-item>
          <el-form-item label="预计追回">
            <el-input-number v-model="form.recoverDays" :min="0" style="width: 100%" />
          </el-form-item>
          <el-form-item label="额外成本">
            <el-input-number v-model="form.extraCost" :min="0" :precision="2" :step="1000" style="width: 100%" />
          </el-form-item>
          <el-form-item label="责任人">
            <el-input v-model="form.owner" />
          </el-form-item>
          <el-form-item label="预计完工日">
            <el-date-picker v-model="form.expectEnd" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
          </el-form-item>
        </div>
        <el-form-item label="赶工措施" prop="measureDesc">
          <el-input v-model="form.measureDesc" type="textarea" :rows="3" placeholder="如：外协真空退火至兄弟单位，同时三班倒抢修本地炉" />
        </el-form-item>
        <el-form-item label="资源协调">
          <el-input v-model="form.resourcePlan" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="expediteDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="onSubmit">提交审批</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import KpiRow from '@/components/KpiRow.vue'
import DataPanel from '@/components/DataPanel.vue'
import { boardApi } from '@/api/board'
import { useUserStore } from '@/store/user'
const user=useUserStore()
const canApprove=computed(()=>user.hasRole('SUPERVISOR'))
const canPlan=computed(()=>['PLANNER','SUPERVISOR'].some(r=>user.hasRole(r)))

const loading = ref(false)
const saving = ref(false)
const scanning = ref(false)
const rows = ref([])
const measureRows = ref([])
const relatedMeasures = ref([])
const current = ref(null)
const drawer = ref(false)

const query = reactive({ alertLevel: '', status: '' })

const expediteDialog = ref(false)
const formRef = ref(null)
const form = reactive({
  alertNo: '', woNo: '', expediteLevel: 'Ⅱ级', measureDesc: '', extraShift: '两班',
  recoverDays: 3, extraCost: 0, resourcePlan: '', owner: '', expectEnd: ''
})
const formRules = {
  expediteLevel: [{ required: true, message: '请选择等级', trigger: 'change' }],
  measureDesc: [{ required: true, message: '请填写赶工措施', trigger: 'blur' }]
}

const kpiCards = computed(() => {
  const r = rows.value
  const red = r.filter((x) => x.alertLevel === '红').length
  const orange = r.filter((x) => x.alertLevel === '橙').length
  const open = r.filter((x) => x.status !== '已解除').length
  const days = r.reduce((s, x) => s + (x.delayDays || 0), 0)
  return [
    { label: '预警总数', value: r.length, unit: '条', tone: 'blue' },
    { label: '红色预警', value: red, unit: '条', tone: 'red' },
    { label: '橙色预警', value: orange, unit: '条', tone: 'amber' },
    { label: '累计延期', value: days, unit: '天', tone: 'purple' },
    { label: '未关闭', value: open, unit: '条', tone: 'blue' }
  ]
})

function levelKey(l) {
  return { 绿: 'green', 黄: 'yellow', 橙: 'orange', 红: 'red' }[l] || 'green'
}
function statusTag(s) {
  return { 已生成: 'warning', 已推送: 'warning', 已处理: 'primary', 已解除: 'success' }[s] || 'info'
}
function approveTag(s) {
  return { 待审批: 'warning', 已批准: 'success', 已驳回: 'danger' }[s] || 'info'
}
function levelRowClass({ row }) {
  if (row.alertLevel === '红') return 'row-risk-red'
  if (row.alertLevel === '橙') return 'row-risk-orange'
  return ''
}

async function reload() {
  loading.value = true
  try {
    const [aRes, mRes] = await Promise.all([
      boardApi.pageDelayAlert({ page: 1, size: 100, ...query }),
      boardApi.pageExpediteMeasure({ page: 1, size: 100 })
    ])
    rows.value = (aRes.data && aRes.data.records) || aRes.data || []
    measureRows.value = (mRes.data && mRes.data.records) || mRes.data || []
  } catch (e) {
    rows.value = []
    measureRows.value = []
  } finally {
    loading.value = false
  }
}

function onReset() {
  query.alertLevel = ''
  query.status = ''
  reload()
}

async function onScan() {
  scanning.value = true
  try {
    const res = await boardApi.scanDelayAlert({})
    const n = (res.data && res.data.newAlertCount) || 0
    const skipped = res.data?.skippedOrders || []
    if (skipped.length) {
      ElMessage.warning({ message: `扫描完成，新增 ${n} 条预警；${skipped.map(o => `${o.woNo}：${o.reason}`).join('；')}`, duration: 10000, showClose: true })
    } else ElMessage.success(`扫描完成，新增 ${n} 条预警`)
    reload()
  } catch (e) { /* 拦截器已提示 */ } finally {
    scanning.value = false
  }
}

async function openDetail(row) {
  current.value = row
  drawer.value = true
  relatedMeasures.value = measureRows.value.filter((m) => m.alertNo === row.alertNo)
}

function openExpedite(row) {
  current.value = row
  Object.assign(form, {
    alertNo: row.alertNo, woNo: row.woNo,
    expediteLevel: row.alertLevel === '红' ? 'Ⅰ级' : 'Ⅱ级',
    measureDesc: '', extraShift: '两班',
    recoverDays: row.delayDays || 1, extraCost: 0,
    resourcePlan: '', owner: row.owner || '', expectEnd: row.forecastEnd || ''
  })
  expediteDialog.value = true
  drawer.value = false
}

async function onSubmit() {
  if (!formRef.value) return
  await formRef.value.validate(async (valid) => {
    if (!valid) return
    saving.value = true
    try {
      await boardApi.createExpediteMeasure({ ...form })
      ElMessage.success('赶工措施已提交审批')
      expediteDialog.value = false
      reload()
    } catch (e) { /* 拦截器已提示 */ } finally {
      saving.value = false
    }
  })
}

async function onApprove(row) {
  try {
    await boardApi.approveExpediteMeasure(row.measureNo, { pass: true })
    ElMessage.success('已批准')
    reload()
  } catch (e) { /* 拦截器已提示 */ }
}

onMounted(reload)
async function reason(title) {const {value}=await ElMessageBox.prompt('请输入原因或处理说明',title,{inputType:'textarea',inputValidator:v=>!!v?.trim()||'请填写说明'});return value}
async function rejectPlan(row) {try {await boardApi.approveExpediteMeasure(row.measureNo,{pass:false,rejectReason:await reason('驳回赶工措施')});ElMessage.success('已驳回');await reload()}catch(e) {}}
async function cancelPlan(row) {try {await boardApi.cancelExpedite(row.measureNo,{reason:await reason('取消赶工措施')});ElMessage.success('已取消，优先级将同步恢复');await reload()}catch(e) {}}
async function closeAlert(row) {try {await boardApi.closeDelayAlert(row.alertNo,{reason:await reason('解除预警')});ElMessage.success('已解除；风险仍存在时下次扫描会重新生成预警');await reload()}catch(e) {}}
async function registerReason(row) {try {await boardApi.registerAlertReason(row.alertNo,{reason:await reason('登记延期归因'),causeCategory:row.causeCategory||'进度与产能'});ElMessage.success('延期原因已保存');await reload()}catch(e) {}}
</script>

<style scoped>
.filter-bar { display: flex; align-items: center; gap: 8px; margin-bottom: 12px; background: #fff; border: 1px solid var(--line); border-radius: 8px; padding: 10px 12px; }
.flex-1 { flex: 1; }
.level-badge {
  display: inline-block;
  width: 22px;
  height: 22px;
  line-height: 22px;
  border-radius: 50%;
  color: #fff;
  font-size: 11px;
  font-weight: 700;
}
.lv-green { background: #12876f; }
.lv-yellow { background: #d4a017; }
.lv-orange { background: #e07b00; }
.lv-red { background: #c0392b; }
.text-red { color: var(--red); font-weight: 600; }
.text-muted { color: var(--ink-3); }
.drawer-title { font-size: 13px; font-weight: 700; margin: 18px 0 8px; padding-left: 8px; border-left: 3px solid var(--blue); }
.form-grid { display: grid; grid-template-columns: 1fr 1fr; column-gap: 18px; }
:deep(.row-risk-red) { background: #fdecea !important; }
:deep(.row-risk-orange) { background: #fdf3e2 !important; }
</style>
