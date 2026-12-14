<template>
  <div>
    <KpiRow :cards="kpiCards" />
    <div class="filter-bar"><el-button v-if="canRegister" type="primary" @click="openLabor">登记工时</el-button><el-button v-if="canAssign" @click="editWorker()">新增人员</el-button><el-button @click="loadAll">刷新</el-button></div>

    <div class="two-col">
      <DataPanel title="人员负荷" :count="workerRows.length" :data="workerRows" :loading="loading" :row-class-name="loadRow" empty-text="暂无人员数据">
        <el-table-column prop="empNo" label="工号" width="90" />
        <el-table-column prop="empName" label="姓名" width="80" />
        <el-table-column prop="team" label="班组" width="100" />
        <el-table-column prop="skillGrade" label="技能等级" width="100" />
        <el-table-column label="负荷" width="130">
          <template #default="{ row }">
            <el-progress
              :percentage="Math.min(100,loadPct(row))"
              :stroke-width="12"
              :color="loadColor(row)"
              :format="() => loadPct(row) + '%'"
            />
          </template>
        </el-table-column>
        <el-table-column label="状态" width="80" align="center">
          <template #default="{ row }">
            <el-tag :type="row.onDuty ? 'success' : 'info'" size="small" effect="plain">
              {{ row.onDuty ? '在岗' : '离岗' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="115" fixed="right">
          <template #default="{ row }">
            <el-button v-if="canAssign" link type="primary" size="small" @click="openDispatch(row)">派工</el-button>
            <el-button v-if="canAssign" link type="primary" @click="editWorker(row)">维护</el-button>
          </template>
        </el-table-column>
      </DataPanel>

      <div>
        <DataPanel title="派工记录" :count="assignRows.length" :data="assignRows" empty-text="暂无派工">
          <el-table-column prop="woNo" label="工单" width="150" />
          <el-table-column prop="opSeq" label="工序" width="65" align="center" />
          <el-table-column prop="empNo" label="工号" width="85" />
          <el-table-column prop="assignQty" label="派工数" width="80" align="right" />
          <el-table-column prop="shift" label="班次" width="70" align="center" />
          <el-table-column label="状态" width="85" align="center">
            <template #default="{ row }">
              <el-tag :type="assignTag(row.status)" size="small" effect="light">{{ row.status }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="80"><template #default="{row}"><el-button v-if="canAssign && row.status==='已派工'" link type="danger" @click="cancelAssignment(row)">取消</el-button></template></el-table-column>
        </DataPanel>

        <DataPanel title="工时记录" :count="laborRows.length" :data="laborRows" empty-text="暂无工时记录">
          <el-table-column prop="laborNo" label="记录号" width="150" />
          <el-table-column prop="workDate" label="日期" width="105" align="center" />
          <el-table-column prop="empNo" label="工号" width="85" />
          <el-table-column prop="prepHours" label="准备" width="70" align="right" />
          <el-table-column prop="runHours" label="加工" width="70" align="right" />
          <el-table-column prop="validHours" label="有效" width="70" align="right" />
          <el-table-column prop="okQty" label="合格数" width="80" align="right" />
          <el-table-column label="状态" width="85" align="center">
            <template #default="{ row }">
              <el-tag :type="laborTag(row.status)" size="small" effect="light">{{ row.status }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="125" fixed="right">
            <template #default="{ row }">
              <el-button
                v-if="canAssign && row.status === '待审核'"
                link
                type="success"
                size="small"
                @click="onAudit(row)"
              >审核</el-button>
              <el-button v-else-if="canRegister && row.status==='待登记'" link type="primary" @click="clockOut(row)">完工打卡</el-button>
              <el-button v-else-if="canRegister && row.status==='已驳回'" link type="warning" @click="correctLabor(row)">补正</el-button>
              <el-button v-else-if="user.hasRole('SUPERVISOR') && row.status==='已审核'" link type="success" @click="settleLabor(row)">结算</el-button>
              <span v-else class="text-muted">—</span>
              <el-button v-if="canAssign && !row.sourceReport && row.status!=='已作废'" link type="danger" @click="voidLabor(row)">作废</el-button>
            </template>
          </el-table-column>
        </DataPanel>
      </div>
    </div>

    <el-dialog v-model="laborDialog" title="工时登记 / 打卡" width="560px">
      <el-alert title="报工会生成待审工时；同日同工序请勿重复手工登记。" type="info" :closable="false" />
      <el-form label-width="100px">
        <el-form-item label="工号"><el-input v-model="laborForm.empNo" :disabled="!canAssign && !user.isAdmin" /></el-form-item>
        <el-form-item label="工单"><el-input v-model="laborForm.woNo" /></el-form-item>
        <el-form-item label="工序"><el-input-number v-model="laborForm.opSeq" :min="10" :step="10" /></el-form-item>
        <el-form-item label="工作日期"><el-date-picker v-model="laborForm.workDate" value-format="YYYY-MM-DD" /></el-form-item>
        <el-form-item label="准备工时"><el-input-number v-model="laborForm.prepHours" :min="0" :max="12" :precision="2" /></el-form-item>
        <el-form-item label="加工工时"><el-input-number v-model="laborForm.runHours" :min="0" :max="12" :precision="2" /></el-form-item>
        <el-form-item label="异常说明"><el-input v-model="laborForm.abnormalNote" /></el-form-item>
      </el-form>
      <template #footer><el-button v-if="!laborForm.laborNo" @click="clockIn">开工打卡</el-button><el-button type="primary" @click="submitLabor">提交工时</el-button></template>
    </el-dialog>
    <el-dialog v-model="workerDialog" title="人员技能与证书维护" width="600px">
      <el-form label-width="105px">
        <el-form-item label="工号"><el-input v-model="workerForm.empNo" :disabled="workerEditing" maxlength="20" /></el-form-item>
        <el-form-item label="姓名"><el-input v-model="workerForm.empName" maxlength="40" /></el-form-item>
        <el-form-item label="车间"><el-input v-model="workerForm.workshop" placeholder="如 W03 机加车间" maxlength="60" /></el-form-item>
        <el-form-item label="班组"><el-input v-model="workerForm.team" maxlength="40" /></el-form-item>
        <el-form-item label="技能等级"><el-input v-model="workerForm.skillGrade" maxlength="20" /></el-form-item>
        <el-form-item label="技能"><el-input v-model="workerForm.skills" placeholder="逗号分隔，如 下料,加工,热处理,检验" maxlength="120" /></el-form-item>
        <el-form-item label="证书"><el-input v-model="workerForm.certificate" maxlength="80" /></el-form-item>
        <el-form-item label="证书有效期"><el-date-picker v-model="workerForm.certificateValidUntil" value-format="YYYY-MM-DD" clearable /></el-form-item>
        <el-form-item label="额定工时"><el-input-number v-model="workerForm.ratedHours" :min="1" :max="12" :precision="1" /></el-form-item>
        <el-form-item label="在岗"><el-switch v-model="workerForm.onDuty" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="workerDialog=false">取消</el-button><el-button type="primary" :loading="saving" @click="saveWorker">保存</el-button></template>
    </el-dialog>
    <el-dialog v-model="dispatchDialog" title="派工" width="560px">
      <el-form :model="form" :rules="formRules" ref="formRef" label-width="100px">
        <el-form-item label="工人">
          <el-input :value="currentWorker ? currentWorker.empNo + ' ' + currentWorker.empName : ''" disabled />
        </el-form-item>
        <el-form-item label="关联工单" prop="woNo">
          <el-input v-model="form.woNo" placeholder="如 WO-2026-10-0143" />
        </el-form-item>
        <el-form-item label="工序号" prop="opSeq">
          <el-input-number v-model="form.opSeq" :min="10" :step="10" style="width: 160px" />
        </el-form-item>
        <el-form-item label="派工数量" prop="assignQty">
          <el-input-number v-model="form.assignQty" :min="1" style="width: 160px" />
        </el-form-item>
        <el-form-item label="加班确认"><el-checkbox v-model="form.overtimeApproved">班组长确认每日超过8小时派工</el-checkbox></el-form-item>
        <el-form-item label="班次">
          <el-select v-model="form.shift" style="width: 160px">
            <el-option v-for="s in ['白班', '夜班', '两班', '中班']" :key="s" :label="s" :value="s" />
          </el-select>
        </el-form-item>
        <el-form-item label="计划开始" prop="planStart">
          <el-date-picker v-model="form.planStart" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" style="width: 100%" />
        </el-form-item>
        <el-form-item label="计划结束" prop="planEnd">
          <el-date-picker v-model="form.planEnd" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" style="width: 100%" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dispatchDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="onSubmit">确认派工</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import KpiRow from '@/components/KpiRow.vue'
import DataPanel from '@/components/DataPanel.vue'
import { laborApi } from '@/api/labor'
import { useUserStore } from '@/store/user'
const user = useUserStore()
const canAssign = computed(()=>['TEAM_LEADER','SUPERVISOR'].some(r=>user.hasRole(r)))
const canRegister = computed(()=>canAssign.value || user.hasRole('OPERATOR'))

const loading = ref(false)
const saving = ref(false)
const workerRows = ref([])
const assignRows = ref([])
const laborRows = ref([])
const currentWorker = ref(null)

const dispatchDialog = ref(false)
const formRef = ref(null)
const form = reactive({
  empNo: '', woNo: '', opSeq: 20, assignQty: 10, shift: '白班', planStart: '', planEnd: '',overtimeApproved:false,requestKey:crypto.randomUUID()
})
const formRules = {
  woNo: [{ required: true, message: '请输入关联工单', trigger: 'blur' }],
  opSeq: [{ required: true, message: '请输入工序号', trigger: 'blur' }],
  assignQty: [{ required: true, message: '请输入派工数量', trigger: 'blur' }],
  planStart: [{ required: true, message: '请选择计划开始', trigger: 'change' }],
  planEnd: [{ required: true, message: '请选择计划结束', trigger: 'change' }]
}

const kpiCards = computed(() => {
  const onDuty = workerRows.value.filter((w) => w.onDuty).length
  const overload = workerRows.value.filter((w) => loadPct(w) > 100).length
  const pending = laborRows.value.filter((r) => r.status === '待审核').length
  const totalHours = laborRows.value.filter(r=>['已审核','已结算'].includes(r.status)).reduce((s, r) => s + Number(r.validHours || 0), 0).toFixed(1)
  return [
    { label: '在岗人数', value: onDuty, unit: '人', tone: 'blue' },
    { label: '超负荷', value: overload, unit: '人', tone: 'red' },
    { label: '待审工时', value: pending, unit: '条', tone: 'amber' },
    { label: '当前列表已审工时', value: totalHours, unit: 'h', tone: 'green' }
  ]
})

function loadPct(w) {
  if (!w.ratedHours) return 0
  return Math.min(150, Math.round(((w.loadedHours || 0) * 100) / w.ratedHours))
}
function loadColor(w) {
  const p = loadPct(w)
  if (p > 100) return '#c0392b'
  if (p > 85) return '#b26a00'
  return '#12876f'
}
function loadRow({ row }) {
  return loadPct(row) > 100 ? 'row-risk-red' : ''
}
function assignTag(s) {
  return { 已派工: 'primary', 执行中: 'success', 已完成: 'info', 已取消: 'info' }[s] || 'info'
}
function laborTag(s) {
  return { 待登记: 'info', 待审核: 'warning', 已审核: 'success', 已驳回: 'danger', 已结算: 'info', 已作废: 'info' }[s] || 'info'
}

async function loadAll() {
  loading.value = true
  try {
    const [wRes, aRes, lRes] = await Promise.all([
      laborApi.pageWorker({ page: 1, size: 100 }),
      laborApi.pageAssignment({ page: 1, size: 50 }),
      laborApi.pageLaborRecord({ page: 1, size: 100 })
    ])
    workerRows.value = (wRes.data && wRes.data.records) || wRes.data || []
    assignRows.value = (aRes.data && aRes.data.records) || aRes.data || []
    laborRows.value = (lRes.data && lRes.data.records) || lRes.data || []
  } catch (e) {
    workerRows.value = []
    assignRows.value = []
    laborRows.value = []
  } finally {
    loading.value = false
  }
}

async function openDispatch(row) {
  currentWorker.value = row
  Object.assign(form, {
    empNo: row.empNo, woNo: '', opSeq: 20, assignQty: 10, shift: '白班', planStart: '', planEnd: '',overtimeApproved:false,requestKey:crypto.randomUUID()
  })
  dispatchDialog.value = true
}

async function onSubmit() {
  if (!formRef.value) return
  await formRef.value.validate(async (valid) => {
    if (!valid) return
    if (form.planEnd <= form.planStart) {
      ElMessage.warning('计划结束时间必须晚于开始时间')
      return
    }
    saving.value = true
    try {
      await laborApi.createAssignment({ ...form })
      ElMessage.success('派工成功')
      dispatchDialog.value = false
      loadAll()
    } catch (e) { /* 拦截器已提示 */ } finally {
      saving.value = false
    }
  })
}

async function onAudit(row) {
  try {
    await ElMessageBox.confirm(
      `审核工时记录 ${row.laborNo}？有效工时 ${row.validHours}h，合格 ${row.okQty} 件。审核后计入成本归集。`,
      '工时审核',
      { confirmButtonText: '通过', cancelButtonText: '驳回', distinguishCancelAndClose: true, type: 'warning' }
    )
    await laborApi.auditLaborRecord(row.laborNo, { pass: true })
    ElMessage.success('已审核通过')
    loadAll()
  } catch (action) {
    if (action === 'cancel') {
      try {
        const { value } = await ElMessageBox.prompt('请输入驳回原因', '驳回工时', {
          confirmButtonText: '确认驳回', cancelButtonText: '取消'
        })
        await laborApi.auditLaborRecord(row.laborNo, { pass: false, rejectReason: value })
        ElMessage.success('已驳回')
        loadAll()
      } catch (e) { /* 取消 */ }
    }
  }
}

const laborDialog=ref(false)
const laborForm=reactive({empNo:user.empNo,woNo:'',opSeq:10,workDate:new Date().toLocaleDateString('sv-SE'),prepHours:0,runHours:0,abnormalNote:'',okQty:0,ngQty:0})
function openLabor(){Object.assign(laborForm,{laborNo:undefined,empNo:user.empNo,woNo:'',opSeq:10,workDate:new Date().toLocaleDateString('sv-SE'),prepHours:0,runHours:0,abnormalNote:'',okQty:0,ngQty:0});laborDialog.value=true}
async function submitLabor(){try{await laborApi.createLaborRecord({...laborForm});laborDialog.value=false;ElMessage.success('工时已提交审核');loadAll()}catch(e){}}
async function clockIn(){try{await laborApi.clockIn({...laborForm});laborDialog.value=false;ElMessage.success('已开工打卡，结束时点击工时记录的完工打卡');loadAll()}catch(e){}}
async function clockOut(row){try{await laborApi.clockOut(row.laborNo);ElMessage.success('完工打卡并提交审核');loadAll()}catch(e){}}
async function cancelAssignment(row){try{await laborApi.cancelAssignment(row.id);loadAll()}catch(e){}}
const workerDialog=ref(false)
const workerEditing=ref(false)
const workerForm=reactive({})
function editWorker(row) {workerEditing.value=!!row;Object.assign(workerForm,{empNo:'',empName:'',team:'',skillGrade:'',skills:'',certificate:'',certificateValidUntil:null,workshop:user.workshop==='全厂'?'':user.workshop,ratedHours:8,onDuty:true},row||{});workerDialog.value=true}
async function saveWorker() {saving.value=true;try {await laborApi.saveWorker({...workerForm});workerDialog.value=false;ElMessage.success('人员信息已保存');await loadAll()}catch(e) {}finally {saving.value=false}}
async function correctLabor(row) {
  if(!row.sourceReport) {openLabor();Object.assign(laborForm,row);return}
  try {const {value}=await ElMessageBox.prompt(`驳回原因：${row.rejectReason||'—'}。报工工时的数量与工时保持原记录，请补正说明；数量有误应先撤销原报工。`,'补正报工工时',{inputType:'textarea',inputValidator:v=>!!v?.trim()||'请输入补正说明'});await laborApi.resubmitLabor(row.laborNo,{note:value});ElMessage.success('已重新提交审核');await loadAll()}catch(e) {}
}
async function settleLabor(row) {try {await ElMessageBox.confirm(`确认结算 ${row.laborNo}？已审核成本不会重复计入。`,'工时结算');await laborApi.settleLabor(row.laborNo);ElMessage.success('已结算');await loadAll()}catch(e) {}}
async function voidLabor(row) {try {const {value}=await ElMessageBox.prompt('填写作废原因；已审核工时会同步冲减成本。','作废手工工时',{inputType:'textarea',inputValidator:v=>!!v?.trim()||'请输入作废原因'});await laborApi.voidLabor(row.laborNo,{reason:value});ElMessage.success('工时已作废');await loadAll()}catch(e) {}}
onMounted(loadAll)
</script>

<style scoped>
.two-col { display: grid; grid-template-columns: 1fr 1fr; gap: 14px; align-items: start; }
.text-muted { color: var(--ink-3); }
:deep(.row-risk-red) { background: #fdecea !important; }
</style>
