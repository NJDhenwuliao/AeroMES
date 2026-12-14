<template>
  <div>
    <KpiRow :cards="kpiCards" />

    <div class="filter-bar">
      <el-select v-model="query.resourceType" placeholder="资源类型" clearable style="width: 120px">
        <el-option v-for="t in ['设备', '工装', '量具']" :key="t" :label="t" :value="t" />
      </el-select>
      <el-select v-model="query.status" placeholder="占用状态" clearable style="width: 120px">
        <el-option v-for="s in ['已登记', '使用中', '已释放']" :key="s" :label="s" :value="s" />
      </el-select>
      <el-button type="primary" @click="reload">查询</el-button>
      <el-button @click="onReset">重置</el-button>
      <div class="flex-1"></div>
      <el-button v-if="canManage" type="primary" plain @click="openCreate">登记占用</el-button>
    </div>

    <DataPanel
      title="资源占用单"
      :count="rows.length"
      :data="rows"
      :loading="loading"
      :row-class-name="conflictRow"
      empty-text="暂无占用记录"
    >
      <el-table-column prop="occupancyNo" label="占用单号" width="170" fixed />
      <el-table-column prop="resourceType" label="类型" width="70" align="center" />
      <el-table-column prop="resourceCode" label="资源编码" width="110" />
      <el-table-column prop="woNo" label="关联工单" width="160" />
      <el-table-column prop="opSeq" label="工序" width="70" align="center" />
      <el-table-column prop="startTime" label="开始时间" width="160" />
      <el-table-column prop="endTime" label="结束时间" width="160" />
      <el-table-column prop="occupyType" label="占用类型" width="100" align="center" />
      <el-table-column prop="operator" label="操作者" width="80" />
      <el-table-column label="冲突" width="70" align="center">
        <template #default="{ row }">
          <el-tag v-if="row.conflict" type="danger" size="small">冲突</el-tag>
          <span v-else class="text-muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="statusTag(row.status)" size="small" effect="light">{{ row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="150" fixed="right">
        <template #default="{ row }">
          <el-button v-if="canManage && row.status==='已登记'" link type="success" @click="onActivate(row)">开始使用</el-button>
          <el-button v-if="canManage && ['已登记','使用中'].includes(row.status)" link type="warning" size="small" @click="onRelease(row)">释放</el-button>
        </template>
      </el-table-column>
    </DataPanel>

    <div class="two-col">
      <DataPanel title="设备台账" :count="equipmentRows.length" :data="equipmentRows" empty-text="暂无设备">
        <el-table-column prop="equipmentCode" label="设备编码" width="100" />
        <el-table-column prop="equipmentName" label="设备名称" min-width="150" show-overflow-tooltip />
        <el-table-column prop="workCenter" label="工作中心" width="120" show-overflow-tooltip />
        <el-table-column prop="runState" label="运行状态" width="90" align="center" />
        <el-table-column prop="utilRate" label="利用率" width="80" align="right" />
        <el-table-column prop="nextMaintain" label="下次保养" width="105" align="center" />
        <el-table-column label="操作" width="90"><template #default="{row}"><el-button v-if="canManage && row.availStatus!=='占用'" link type="primary" @click="toggleEquipment(row)">{{row.availStatus==='停用'?'启用':'停用'}}</el-button></template></el-table-column>
      </DataPanel>

      <DataPanel title="工装 / 量具台账" :count="toolingRows.length" :data="toolingRows" empty-text="暂无工装">
        <el-table-column prop="toolingCode" label="编码" width="100" />
        <el-table-column prop="toolingName" label="名称" min-width="160" show-overflow-tooltip />
        <el-table-column prop="toolingType" label="类型" width="90" align="center" />
        <el-table-column prop="status" label="状态" width="85" align="center" />
        <el-table-column prop="holder" label="持有人" width="80" />
        <el-table-column prop="calValidUntil" label="检定有效期" width="110" align="center" />
      </DataPanel>
    </div>

    <el-dialog v-model="createDialog" title="登记资源占用" width="620px">
      <el-form :model="form" :rules="formRules" ref="formRef" label-width="100px">
        <div class="form-grid">
          <el-form-item label="资源类型" prop="resourceType">
            <el-select v-model="form.resourceType" style="width: 100%">
              <el-option v-for="t in ['设备', '工装', '量具']" :key="t" :label="t" :value="t" />
            </el-select>
          </el-form-item>
          <el-form-item label="资源编码" prop="resourceCode">
            <el-select v-model="form.resourceCode" filterable allow-create style="width: 100%">
              <el-option v-for="e in resourceOptions" :key="e.code" :label="e.code + ' ' + e.name" :value="e.code" />
            </el-select>
          </el-form-item>
          <el-form-item label="关联工单" prop="woNo">
            <el-input v-model="form.woNo" placeholder="如 WO-2026-10-0143" />
          </el-form-item>
          <el-form-item label="工序号">
            <el-input-number v-model="form.opSeq" :min="10" :step="10" style="width: 100%" />
          </el-form-item>
          <el-form-item label="开始时间" prop="startTime">
            <el-date-picker v-model="form.startTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" style="width: 100%" />
          </el-form-item>
          <el-form-item label="结束时间" prop="endTime">
            <el-date-picker v-model="form.endTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" style="width: 100%" />
          </el-form-item>
          <el-form-item label="占用类型">
            <el-select v-model="form.occupyType" style="width: 100%">
              <el-option v-for="t in ['正常加工', '加班赶工', '调试试切', '设备保养']" :key="t" :label="t" :value="t" />
            </el-select>
          </el-form-item>
          <el-form-item label="操作者">
            <el-input :model-value="user.empName" disabled />
          </el-form-item>
        </div>
        <el-alert
          v-if="conflictMsg"
          :title="conflictMsg"
          type="error"
          :closable="false"
          show-icon
          style="margin-top: 6px"
        />
      </el-form>
      <template #footer>
        <el-button @click="createDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="onSubmit">提交占用</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import KpiRow from '@/components/KpiRow.vue'
import DataPanel from '@/components/DataPanel.vue'
import { processApi } from '@/api/process'
import { useUserStore } from '@/store/user'
const user=useUserStore()
const canManage=computed(()=>['TEAM_LEADER','SUPERVISOR'].some(r=>user.hasRole(r)))

const loading = ref(false)
const saving = ref(false)
const rows = ref([])
const equipmentRows = ref([])
const toolingRows = ref([])
const resourceOptions = ref([])
const conflictMsg = ref('')

const query = reactive({ resourceType: '', status: '' })

const createDialog = ref(false)
const formRef = ref(null)
const form = reactive({
  resourceType: '设备', resourceCode: '', woNo: '', opSeq: 10,
  startTime: '', endTime: '', occupyType: '正常加工', operator: ''
})
const formRules = {
  resourceType: [{ required: true, message: '请选择类型', trigger: 'change' }],
  resourceCode: [{ required: true, message: '请选择资源', trigger: 'change' }],
  woNo: [{required:true,message:'请输入工单号',trigger:'blur'}],
  startTime: [{ required: true, message: '请选择开始时间', trigger: 'change' }],
  endTime: [{ required: true, message: '请选择结束时间', trigger: 'change' }]
}

const kpiCards = computed(() => {
  const total = rows.value.length
  const occupying = rows.value.filter((r) => r.status === '使用中').length
  const conflict = rows.value.filter((r) => r.conflict).length
  const eqBusy = equipmentRows.value.filter((e) => e.availStatus === '占用').length
  return [
    { label: '占用单总数', value: total, unit: '张', tone: 'blue' },
    { label: '占用中', value: occupying, unit: '张', tone: 'green' },
    { label: '占用冲突', value: conflict, unit: '项', tone: 'red' },
    { label: '设备占用数', value: eqBusy, unit: '台', tone: 'amber' }
  ]
})

function statusTag(s) {
  return { 已登记: 'warning', 使用中: 'success', 已释放: 'info' }[s] || 'info'
}
function conflictRow({ row }) {
  return row.conflict ? 'row-risk-red' : ''
}

async function reload() {
  loading.value = true
  try {
    const res = await processApi.pageOccupancy({ page: 1, size: 100, ...query })
    rows.value = (res.data && res.data.records) || res.data || []
  } catch (e) {
    rows.value = []
  } finally {
    loading.value = false
  }
}

async function loadLedgers() {
  try {
    const [eqRes, tlRes] = await Promise.all([
      processApi.pageEquipment({ page: 1, size: 100 }),
      processApi.pageTooling({ page: 1, size: 100 })
    ])
    equipmentRows.value = (eqRes.data && eqRes.data.records) || eqRes.data || []
    toolingRows.value = (tlRes.data && tlRes.data.records) || tlRes.data || []
  } catch (e) {
    equipmentRows.value = []
    toolingRows.value = []
  }
}

function onReset() {
  query.resourceType = ''
  query.status = ''
  reload()
}

async function refreshResourceOptions() {
  if (form.resourceType === '设备') {
    resourceOptions.value = equipmentRows.value.map((e) => ({ code: e.equipmentCode, name: e.equipmentName }))
  } else {
    resourceOptions.value = toolingRows.value.map((t) => ({ code: t.toolingCode, name: t.toolingName }))
  }
  form.resourceCode = ''
}
watch(() => form.resourceType, refreshResourceOptions)

async function openCreate() {
  Object.assign(form, {
    resourceType: '设备', resourceCode: '', woNo: '', opSeq: 10,
    startTime: '', endTime: '', occupyType: '正常加工', operator: ''
  })
  conflictMsg.value = ''
  createDialog.value = true
  await refreshResourceOptions()
}

// 冲突预检：时间区间是否有重叠
watch(
  () => [form.resourceCode, form.startTime, form.endTime],
  async () => {
    if (!form.resourceCode || !form.startTime || !form.endTime) {
      conflictMsg.value = ''
      return
    }
    try {
      const res = await processApi.checkConflict({
        resourceType:form.resourceType,
        resourceCode: form.resourceCode,
        startTime: form.startTime,
        endTime: form.endTime
      })
      const hit = res.data
      conflictMsg.value = hit && hit.conflict
        ? `该资源在此时间段已被占用（占用单 ${hit.occupancyNo}，${hit.startTime} ~ ${hit.endTime}），提交将被拦截`
        : ''
    } catch (e) {
      conflictMsg.value = ''
    }
  }
)

async function onSubmit() {
  if (!formRef.value) return
  await formRef.value.validate(async (valid) => {
    if (!valid) return
    if (form.endTime <= form.startTime) {
      ElMessage.warning('结束时间必须晚于开始时间')
      return
    }
    saving.value = true
    try {
      await processApi.createOccupancy({ ...form })
      ElMessage.success('占用已登记')
      createDialog.value = false
      reload()
      loadLedgers()
    } catch (e) { /* 拦截器已提示 */ } finally {
      saving.value = false
    }
  })
}

async function onRelease(row) {
  try {
    await ElMessageBox.confirm(`确认释放 ${row.resourceCode} 的占用单 ${row.occupancyNo}？`, '释放确认', {
      confirmButtonText: '释放', cancelButtonText: '取消', type: 'warning'
    })
    await processApi.releaseOccupancy(row.occupancyNo)
    ElMessage.success('已释放')
    reload()
    loadLedgers()
  } catch (e) { /* 取消或失败 */ }
}
async function onActivate(row) {try {await processApi.activateOccupancy(row.occupancyNo);ElMessage.success('已开始使用');await Promise.all([reload(),loadLedgers()])}catch(e) {}}
async function toggleEquipment(row) {try {const state=row.availStatus==='停用'?'可用':'停用';await ElMessageBox.confirm(`确认将 ${row.equipmentCode} 设为${state}？`,'设备状态');await processApi.updateEquipmentState(row.equipmentCode,{availStatus:state});await loadLedgers()}catch(e) {}}

onMounted(() => {
  reload()
  loadLedgers()
})
</script>

<style scoped>
.filter-bar { display: flex; align-items: center; gap: 8px; margin-bottom: 12px; background: #fff; border: 1px solid var(--line); border-radius: 8px; padding: 10px 12px; }
.flex-1 { flex: 1; }
.two-col { display: grid; grid-template-columns: 1fr 1fr; gap: 14px; align-items: start; }
.form-grid { display: grid; grid-template-columns: 1fr 1fr; column-gap: 18px; }
.text-muted { color: var(--ink-3); }
:deep(.row-risk-red) { background: #fdecea !important; }
</style>
