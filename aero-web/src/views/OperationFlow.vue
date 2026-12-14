<template>
  <div>
    <KpiRow :cards="kpiCards" />

    <div class="filter-bar">
      <el-select v-model="query.woNo" placeholder="选择工单" filterable clearable style="width: 240px" @change="onWoChange">
        <el-option v-for="w in woOptions" :key="w.woNo" :label="w.woNo + '  ' + w.partNo" :value="w.woNo" />
      </el-select>
      <el-button type="primary" @click="loadAll">刷新</el-button>
      <div class="flex-1"></div>
      <el-button type="success" plain :disabled="!canOperate || !canStart" @click="onStart">开工</el-button>
      <el-button type="warning" plain :disabled="!canOperate || !canReport" @click="openReport">报工</el-button>
      <el-button type="success" plain :disabled="!canInspect || !selectedOp || selectedOp.status !== '待检验'" @click="openInspection">检验</el-button>
      <el-button type="primary" plain :disabled="!canOperate || !selectedOp || selectedOp.status !== '已完工' || selectedOp.transferred" @click="onTransfer">转下道</el-button>
      <el-button type="info" plain :disabled="!canOperate || !canHold" @click="onHold">挂起</el-button>
      <el-button type="primary" plain :disabled="!canOperate || !selectedOp || selectedOp.status !== '已挂起'" @click="onResume">恢复</el-button>
    </div>

    <!-- 工序时间轴 -->
    <div class="panel">
      <div class="panel-head">
        <div class="panel-title">
          工序流转
          <span v-if="currentWo" class="panel-count">{{ currentWo.woNo }} · {{ currentWo.status }}</span>
        </div>
      </div>
      <div class="panel-body">
        <div v-if="opRows.length" class="op-flow">
          <div
            v-for="(op, i) in opRows"
            :key="op.opSeq"
            class="op-node"
            :class="[opClass(op), { active: selectedOp && selectedOp.opSeq === op.opSeq }]"
            @click="selectedOp = op"
          >
            <div class="op-seq">{{ op.opSeq }}</div>
            <div class="op-name">{{ op.opName }}</div>
            <div class="op-status">{{ op.status }}</div>
            <div class="op-meta">
              {{ op.doneQty }}/{{ op.planQty }}
              <span v-if="op.keyOp" class="key-mark">关键</span>
            </div>
            <div v-if="i < opRows.length - 1" class="op-arrow"></div>
          </div>
        </div>
        <div v-else class="empty-tip">请先选择工单</div>
      </div>
    </div>

    <div class="two-col">
      <DataPanel
        :title="selectedOp ? '工序参数 · 工序 ' + selectedOp.opSeq + ' ' + selectedOp.opName : '工序参数'"
        :count="null"
        :data="selectedOp ? [selectedOp] : []"
        empty-text="请点击上方工序节点"
      >
        <el-table-column prop="opCode" label="工序编码" width="110" />
        <el-table-column prop="planHours" label="计划工时" width="90" align="right" />
        <el-table-column prop="actualHours" label="实耗工时" width="90" align="right" />
        <el-table-column prop="equipmentCode" label="设备" width="100" />
        <el-table-column prop="toolingCode" label="工装" width="100" />
        <el-table-column prop="assigneeName" label="承做" width="80" />
        <el-table-column prop="startTime" label="开工时间" width="160" />
        <el-table-column label="完工时间" width="160">
          <template #default="{ row }">{{ row.endTime || '—' }}</template>
        </el-table-column>
      </DataPanel>

      <DataPanel title="工序流转日志" :count="logRows.length" :data="logRows" empty-text="暂无流转记录">
        <el-table-column prop="opSeq" label="工序" width="70" align="center" />
        <el-table-column prop="action" label="动作" width="90" align="center" />
        <el-table-column prop="qty" label="数量" width="80" align="right" />
        <el-table-column prop="operator" label="操作人" width="90" />
        <el-table-column prop="opTime" label="时间" width="160" />
        <el-table-column prop="remark" label="备注" min-width="160" show-overflow-tooltip />
      </DataPanel>
    </div>

    <DataPanel title="报工记录" :count="reportRows.length" :data="reportRows" empty-text="暂无报工">
      <el-table-column prop="reportNo" label="报工单号" width="160" />
      <el-table-column prop="opSeq" label="工序" width="70" align="center" />
      <el-table-column prop="reportQty" label="报工数量" width="90" align="right" />
      <el-table-column prop="okQty" label="合格" width="80" align="right" />
      <el-table-column prop="ngQty" label="不合格" width="80" align="right" />
      <el-table-column prop="prepHours" label="准备工时" width="90" align="right" />
      <el-table-column prop="runHours" label="加工工时" width="90" align="right" />
      <el-table-column prop="reporter" label="报工人" width="90" />
      <el-table-column prop="reportTime" label="报工时间" width="160" />
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="reportTag(row.status)" size="small" effect="light">{{ row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="90" fixed="right"><template #default="{row}"><el-button v-if="canRevoke && !row.revoked" link type="danger" @click="revokeReport(row)">撤销</el-button></template></el-table-column>
    </DataPanel>
    <DataPanel title="检验与处置记录" :count="inspectionRows.length" :data="inspectionRows" empty-text="暂无检验记录">
      <el-table-column prop="inspectNo" label="检验编号" min-width="170" />
      <el-table-column prop="opSeq" label="工序" width="65" />
      <el-table-column prop="inspectType" label="检验类型" width="90" />
      <el-table-column prop="inspectedQty" label="交检数量" width="90" />
      <el-table-column prop="ngQty" label="不良数" width="80" />
      <el-table-column prop="result" label="结论" width="90" />
      <el-table-column prop="defectItem" label="缺陷项" min-width="140" />
      <el-table-column prop="inspector" label="检验员" width="90" />
      <el-table-column prop="inspectTime" label="检验时间" min-width="170" />
    </DataPanel>

    <el-dialog v-model="inspectionDialog" title="检验与不良处置" width="520px">
      <el-form label-width="100px">
        <el-form-item label="检验类型"><el-select v-model="inspection.inspectType"><el-option v-for="s in ['专检','首件','终检','巡检']" :key="s" :value="s" /></el-select></el-form-item>
        <el-form-item label="结论"><el-select v-model="inspection.result"><el-option v-for="s in ['合格','返工','返修','报废','让步接收']" :key="s" :value="s" /></el-select></el-form-item>
        <el-form-item label="不良数"><el-input-number v-model="inspection.ngQty" :min="0" :max="selectedOp?.inspectionQty || 0" /></el-form-item>
        <el-form-item label="缺陷项"><el-input v-model="inspection.defectItem" /></el-form-item>
        <el-form-item v-if="inspection.result === '报废'" label="报废联签"><span>班组长先确认数量，再由另一名检验员提交检验。</span><el-button v-if="user.hasRole('TEAM_LEADER')" @click="confirmScrap">班组长确认</el-button></el-form-item>
      </el-form>
      <template #footer><el-button @click="inspectionDialog=false">取消</el-button><el-button type="primary" :loading="saving" @click="submitInspection">提交检验</el-button></template>
    </el-dialog>
    <!-- 报工对话框 -->
    <el-dialog v-model="reportDialog" title="工序报工" width="560px">
      <el-alert
        v-if="selectedOp"
        :title="`工序 ${selectedOp.opSeq} ${selectedOp.opName} · 计划 ${selectedOp.planQty} 件 · 已完工 ${selectedOp.doneQty} 件`"
        type="info"
        :closable="false"
        show-icon
        style="margin-bottom: 14px"
      />
      <el-form :model="reportForm" :rules="reportRules" ref="reportRef" label-width="100px">
        <el-form-item label="报工数量" prop="reportQty">
          <el-input-number v-model="reportForm.reportQty" :min="1" :max="maxReportQty" style="width: 180px" />
          <span class="unit-hint">最多 {{ maxReportQty }} 件</span>
        </el-form-item>
        <el-form-item label="不合格数">
          <el-input-number v-model="reportForm.ngQty" :min="0" :max="reportForm.reportQty" style="width: 180px" />
        </el-form-item>
        <el-form-item label="报工工号"><el-input v-model="reportForm.empNo" :disabled="!user.hasRole('TEAM_LEADER') && !user.isAdmin" /></el-form-item>
        <el-form-item v-if="reportForm.ngQty > 0" label="不良处置"><el-select v-model="reportForm.disposition"><el-option v-for="s in ['返工','返修','报废','让步接收']" :key="s" :value="s" /></el-select></el-form-item>
        <el-form-item v-if="reportForm.ngQty > 0" label="不良项"><el-input v-model="reportForm.defectItem" /></el-form-item>
        <el-form-item label="准备工时">
          <el-input-number v-model="reportForm.prepHours" :min="0" :precision="2" :step="0.1" style="width: 180px" />
        </el-form-item>
        <el-form-item label="加工工时">
          <el-input-number v-model="reportForm.runHours" :min="0" :precision="2" :step="0.1" style="width: 180px" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="reportForm.remark" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="reportDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="onSubmitReport">提交报工</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import KpiRow from '@/components/KpiRow.vue'
import DataPanel from '@/components/DataPanel.vue'
import { orderApi } from '@/api/order'
import { processApi } from '@/api/process'
import { useUserStore } from '@/store/user'
const user = useUserStore()
const canOperate = computed(() => ['OPERATOR','TEAM_LEADER','SUPERVISOR'].some(r => user.hasRole(r)))
const canInspect = computed(() => ['QC','TEAM_LEADER'].some(r => user.hasRole(r)))
const canRevoke=computed(()=>['TEAM_LEADER','SUPERVISOR'].some(r=>user.hasRole(r)))
const inspectionRows=ref([])
async function revokeReport(row) {try {const {value}=await ElMessageBox.prompt('仅尚未检验或转序的报工可撤销，请填写原因。','撤销报工',{inputType:'textarea',inputValidator:v=>!!v?.trim()||'请输入原因'});await processApi.revokeReport(row.reportNo,{reason:value});ElMessage.success('报工已撤销，工时及成本将同步冲回');await loadAll()}catch(e) {}}

const woOptions = ref([])
const currentWo = ref(null)
const opRows = ref([])
const logRows = ref([])
const reportRows = ref([])
const selectedOp = ref(null)
const saving = ref(false)
const query = reactive({ woNo: '' })

const reportDialog = ref(false)
const reportRef = ref(null)
const reportForm = reactive({ reportQty: 1, ngQty: 0, prepHours: 0, runHours: 0, remark: '', disposition: '返工', defectItem: '', empNo: user.empNo, requestKey: '' })
const reportRules = {
  reportQty: [{ required: true, message: '请输入报工数量', trigger: 'blur' }]
}

const kpiCards = computed(() => {
  const ops = opRows.value
  const done = ops.filter((o) => o.status === '已完工').length
  const running = ops.filter((o) => o.status === '加工中').length
  const okQty = ops.reduce((s, o) => s + (o.okQty || 0), 0)
  const ngQty = ops.reduce((s, o) => s + (o.ngQty || 0), 0)
  const rate = okQty + ngQty > 0 ? ((okQty * 100) / (okQty + ngQty)).toFixed(2) : '—'
  return [
    { label: '工序总数', value: ops.length, unit: '道', tone: 'blue' },
    { label: '已完工', value: done, unit: '道', tone: 'green' },
    { label: '加工中', value: running, unit: '道', tone: 'amber' },
    { label: '当前工序合格占比', value: rate, unit: '%', tone: 'purple' }
  ]
})

const maxReportQty = computed(() => {
  if (!selectedOp.value) return 1
  return Math.max(1, selectedOp.value.reworkPending || (selectedOp.value.planQty || 0) - (selectedOp.value.doneQty || 0))
})
const canStart = computed(() => selectedOp.value && selectedOp.value.status === '待开工')
const canReport = computed(() => selectedOp.value && ['加工中', '已派工'].indexOf(selectedOp.value.status) >= 0)
const canHold = computed(() => selectedOp.value && selectedOp.value.status === '加工中')

function opClass(op) {
  return {
    已完工: 'is-done',
    加工中: 'is-running',
    待检验: 'is-inspect',
    已挂起: 'is-hold',
    待开工: 'is-wait',
    已派工: 'is-wait'
  }[op.status] || ''
}
function reportTag(s) {
  return { 已提交: 'primary', 已审核: 'success', 已作废: 'info', 待审核: 'warning' }[s] || 'info'
}

async function loadWoOptions() {
  try {
    const res = await orderApi.pageWorkOrder({ page: 1, size: 100 })
    woOptions.value = (res.data && res.data.records) || res.data || []
    if (!query.woNo && woOptions.value.length) {
      query.woNo = woOptions.value[0].woNo
    }
  } catch (e) {
    woOptions.value = []
  }
}

async function loadAll() {
  if (!query.woNo) {currentWo.value=null;opRows.value=[];reportRows.value=[];inspectionRows.value=[];logRows.value=[];selectedOp.value=null;return}
  currentWo.value = woOptions.value.find((w) => w.woNo === query.woNo) || { woNo: query.woNo }
  try {
    const [opRes, repRes, inspectRes,woRes] = await Promise.all([
      processApi.listOperation(query.woNo),
      processApi.pageReport({ page: 1, size: 50, woNo: query.woNo }),
      processApi.pageInspection({page:1,size:100,woNo:query.woNo}),
      orderApi.getWorkOrder(query.woNo)
    ])
    opRows.value = opRes.data || []
    reportRows.value = (repRes.data && repRes.data.records) || repRes.data || []
    inspectionRows.value=inspectRes.data?.records||[]
    currentWo.value=woRes.data
    // 默认选中第一个未完工工序
    const t = opRows.value.find((o) => ['加工中', '待检验', '已挂起'].includes(o.status) || (o.status === '已完工' && !o.transferred)) || opRows.value.find(o => o.status === '待开工')
    selectedOp.value = t || opRows.value[0] || null
    loadLog()
  } catch (e) {
    opRows.value = []
    reportRows.value = []
    inspectionRows.value=[]
    selectedOp.value=null
    logRows.value=[]
  }
}

async function loadLog() {
  if (!selectedOp.value) { logRows.value = []; return }
  try {
    const res = await processApi.listOperationLog(query.woNo, selectedOp.value.opSeq)
    logRows.value = res.data || []
  } catch (e) {
    logRows.value = []
  }
}

function onWoChange() {
  loadAll()
}

async function onStart() {
  try {
    await ElMessageBox.confirm(
      `确认对工序 ${selectedOp.value.opSeq} ${selectedOp.value.opName} 开工？`,
      '开工确认',
      { confirmButtonText: '开工', cancelButtonText: '取消', type: 'warning' }
    )
    await processApi.startOperation({ woNo: query.woNo, opSeq: selectedOp.value.opSeq })
    ElMessage.success('已开工')
    await loadAll()
  } catch (e) { /* 取消或失败 */ }
}

function openReport() {
  const op = selectedOp.value
  if (!op) return
  Object.assign(reportForm, {
    reportQty: maxReportQty.value,
    ngQty: 0,
    prepHours: 0,
    runHours: 0,
    remark: '', disposition: '返工', defectItem: '', empNo: user.empNo, requestKey: crypto.randomUUID()
  })
  reportDialog.value = true
}

async function onSubmitReport() {
  if (!reportRef.value) return
  await reportRef.value.validate(async (valid) => {
    if (!valid) return
    saving.value = true
    try {
      await processApi.createReport({
        woNo: query.woNo,
        opSeq: selectedOp.value.opSeq,
        ...reportForm,
        okQty: reportForm.reportQty - reportForm.ngQty
      })
      ElMessage.success('报工已提交')
      reportDialog.value = false
      await loadAll()
    } catch (e) { /* 拦截器已提示 */ } finally {
      saving.value = false
    }
  })
}

async function onHold() {
  try {
    const { value } = await ElMessageBox.prompt('请输入挂起原因', '工序挂起', {
      confirmButtonText: '挂起', cancelButtonText: '取消',
      inputPlaceholder: '如：真空退火炉故障停机'
    })
    await processApi.holdOperation({ woNo: query.woNo, opSeq: selectedOp.value.opSeq, holdReason: value })
    ElMessage.success('已挂起')
    await loadAll()
  } catch (e) { /* 取消或失败 */ }
}

async function onResume() {
  try {
    await processApi.resumeOperation({ woNo: query.woNo, opSeq: selectedOp.value.opSeq })
    ElMessage.success('已恢复')
    await loadAll()
  } catch (e) { /* 拦截器已提示 */ }
}

const inspectionDialog = ref(false)
const inspection = reactive({ inspectType: '专检', result: '合格', ngQty: 0, defectItem: '', scrapConfirmed: false })
function openInspection() { Object.assign(inspection, { inspectType: '专检', result: selectedOp.value.ngQty > 0 ? '返工' : '合格', ngQty: selectedOp.value.ngQty || 0, defectItem: '', scrapConfirmed: false }); inspectionDialog.value = true }
async function submitInspection() { saving.value=true; try { await processApi.createInspection({ woNo:query.woNo,opSeq:selectedOp.value.opSeq,...inspection }); inspectionDialog.value=false;ElMessage.success('检验已记录');await loadAll() } finally {saving.value=false} }
async function confirmScrap() {try {await processApi.approveScrap({woNo:query.woNo,opSeq:selectedOp.value.opSeq,ngQty:inspection.ngQty,reason:inspection.defectItem});ElMessage.success('报废已确认，请由另一名检验员签认')}catch(e) {}}
async function onTransfer() { try { await processApi.transferOperation({woNo:query.woNo,opSeq:selectedOp.value.opSeq});ElMessage.success('已转下道');await loadAll() } catch(e) {} }
watch(selectedOp,loadLog)
onMounted(async () => {
  await loadWoOptions()
  await loadAll()
})
</script>

<style scoped>
.filter-bar { display: flex; align-items: center; gap: 8px; margin-bottom: 12px; background: #fff; border: 1px solid var(--line); border-radius: 8px; padding: 10px 12px; }
.flex-1 { flex: 1; }
.panel { background: #fff; border: 1px solid var(--line); border-radius: 8px; margin-bottom: 14px; }
.panel-head { padding: 9px 14px; border-bottom: 1px solid var(--line); background: #fbfcfd; }
.panel-title { font-size: 13px; font-weight: 700; display: flex; gap: 8px; align-items: center; }
.panel-count { font-size: 11px; font-weight: 400; color: var(--ink-3); }
.panel-body { padding: 16px 14px; }
.op-flow { display: flex; overflow-x: auto; padding-bottom: 4px; }
.op-node {
  position: relative;
  min-width: 118px;
  flex: none;
  border: 1px solid var(--line);
  border-radius: 7px;
  padding: 8px 10px;
  background: #fff;
  cursor: pointer;
  margin-right: 26px;
  transition: all .15s;
}
.op-node:last-child { margin-right: 0; }
.op-node.active { border-color: var(--blue); box-shadow: 0 0 0 2px rgba(15,76,129,.12); }
.op-seq { font-size: 15px; font-weight: 700; color: var(--ink-3); }
.op-name { font-size: 12.5px; font-weight: 600; color: var(--ink); margin-bottom: 2px; }
.op-status { font-size: 11.5px; color: var(--ink-2); }
.op-meta { font-size: 11px; color: var(--ink-3); margin-top: 2px; }
.key-mark { color: var(--red); margin-left: 4px; }
.op-arrow {
  position: absolute;
  right: -20px;
  top: 50%;
  width: 14px;
  height: 1px;
  background: var(--line);
}
.op-arrow::after {
  content: '';
  position: absolute;
  right: 0;
  top: -3px;
  border-left: 6px solid var(--line);
  border-top: 3.5px solid transparent;
  border-bottom: 3.5px solid transparent;
}
.op-node.is-done { background: var(--green-bg); border-color: #b6e0d5; }
.op-node.is-done .op-seq { color: var(--green); }
.op-node.is-running { background: var(--blue-xl); border-color: #b8d4ec; }
.op-node.is-running .op-seq { color: var(--blue); }
.op-node.is-inspect { background: var(--amber-bg); border-color: #f0d8ae; }
.op-node.is-inspect .op-seq { color: var(--amber); }
.op-node.is-hold { background: var(--red-bg); border-color: #f3c3bd; }
.op-node.is-hold .op-seq { color: var(--red); }
.op-node.is-wait { background: #fafbfc; }
.two-col { display: grid; grid-template-columns: 1.1fr 1fr; gap: 14px; align-items: start; }
.empty-tip { color: var(--ink-3); font-size: 12px; padding: 8px 0; }
.unit-hint { margin-left: 8px; color: var(--ink-3); font-size: 12px; }
</style>
