<template>
  <div>
    <KpiRow :cards="kpiCards" />
    <div class="route-toolbar">
      <el-button v-if="canManage" type="primary" plain @click="createDialog = true">新建工艺路线</el-button>
      <el-button @click="reload">刷新</el-button>
      <el-button v-if="canManage && current?.status === '拟制'" type="primary" @click="openOperation()">添加工序</el-button>
      <el-button v-if="canManage && ['已生效','已停用'].includes(current?.status)" @click="reviseRoute">修订路线</el-button>
      <el-button :disabled="!current" @click="showRevisions">版本比对</el-button>
      <span>路线须包含下料→加工→热处理→检验，关键工序须配置专检或首件鉴定。</span>
    </div>

    <div class="two-col">
      <DataPanel title="工艺路线" :count="routeRows.length" :data="routeRows" :loading="loading" empty-text="暂无工艺路线">
        <el-table-column prop="routeCode" label="路线编码" width="110" />
        <el-table-column prop="routeName" label="路线名称" min-width="170" show-overflow-tooltip />
        <el-table-column prop="versionNo" label="版本" width="70" align="center" />
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.status)" size="small" effect="light">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="210" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="selectRoute(row)">工序</el-button>
            <el-button v-if="canManage && row.status === '拟制'" link type="success" size="small" @click="submitRoute(row)">提交审批</el-button>
            <el-button v-if="canApprove && row.status === '待审批'" link type="warning" size="small" @click="rejectRoute(row)">退回</el-button>
            <el-button v-if="canManage && row.status === '已生效'" link type="warning" size="small" @click="disableRoute(row)">停用</el-button>
            <el-button v-if="canManage && row.status === '已停用'" link type="primary" size="small" @click="reopenRoute(row)">启封</el-button>
            <el-button
              v-if="canApprove && row.status === '待审批'"
              link
              type="success"
              size="small"
              @click.stop="onApprove(row)"
            >审批</el-button>
          </template>
        </el-table-column>
      </DataPanel>

      <DataPanel
        :title="current ? '工序明细 · ' + current.routeCode : '工序明细'"
        :count="opRows.length"
        :data="opRows"
        empty-text="请在左侧选择一条工艺路线"
      >
        <el-table-column prop="opSeq" label="工序号" width="70" align="center" />
        <el-table-column prop="opName" label="工序名称" width="110" />
        <el-table-column prop="equipmentType" label="设备类型" width="130" />
        <el-table-column prop="workCenter" label="工作中心" width="130" show-overflow-tooltip />
        <el-table-column prop="mainEquipment" label="主设备" width="120" show-overflow-tooltip />
        <el-table-column prop="stdHours" label="标准工时" width="90" align="right" />
        <el-table-column prop="hourUnit" label="单位" width="70" align="center" />
        <el-table-column prop="inspectMethod" label="检验方式" width="90" align="center" />
        <el-table-column label="关键" width="60" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.keyOp" type="danger" size="small" effect="plain">关键</el-tag>
          </template>
        </el-table-column>
        <el-table-column v-if="canManage && current?.status === '拟制'" label="操作" width="70" fixed="right">
          <template #default="{ row }"><el-button link type="primary" @click="openOperation(row)">编辑</el-button></template>
        </el-table-column>
      </DataPanel>
    </div>

    <el-dialog v-model="revisionDialog" title="历史路线与当前版本比对" width="1100px">
      <el-select v-model="selectedRevision" placeholder="选择历史版本" @change="compareRevision"><el-option v-for="r in revisionRows" :key="r.id" :value="r.id" :label="r.versionNo" /></el-select>
      <el-alert :title="revisionNote || '尚无历史版本。修订时会保存完整路线与工序快照，历史工单保持原工序快照。'" type="info" :closable="false" />
      <el-table :data="comparisonRows" border size="small" max-height="500">
        <el-table-column prop="opSeq" label="工序" width="65" />
        <el-table-column prop="field" label="属性" width="130" />
        <el-table-column prop="before" label="历史版本" min-width="250" />
        <el-table-column prop="after" label="当前版本" min-width="250" />
      </el-table>
    </el-dialog>
    <el-dialog v-model="createDialog" title="新建工艺路线" width="700px">
      <el-form :model="form" :rules="formRules" ref="formRef" label-width="100px">
        <div class="form-grid">
          <el-form-item label="路线编码">
            <el-input v-model="form.routeCode" placeholder="留空自动生成" />
          </el-form-item>
          <el-form-item label="路线名称" prop="routeName">
            <el-input v-model="form.routeName" />
          </el-form-item>
          <el-form-item label="适用分类" prop="partCategoryCode">
            <el-select v-model="form.partCategoryCode" filterable>
              <el-option v-for="c in categories" :key="c.categoryCode" :label="c.categoryName" :value="c.categoryCode" />
            </el-select>
          </el-form-item>
          <el-form-item label="版本号">
            <el-input v-model="form.versionNo" placeholder="如 A.1" />
          </el-form-item>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="createDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="onSubmit">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="operationDialog" :title="operationEditing ? '调整工序参数' : '添加工序'" width="700px">
      <el-form ref="operationRef" :model="operation" :rules="operationRules" label-width="105px">
        <div class="form-grid">
          <el-form-item label="工序号" prop="opSeq"><el-input-number v-model="operation.opSeq" :min="1" :step="10" :precision="0" :disabled="operationEditing" /></el-form-item>
          <el-form-item label="工序名称" prop="opName"><el-input v-model="operation.opName" placeholder="如下料、加工、热处理、检验" /></el-form-item>
          <el-form-item label="工序编码"><el-input v-model="operation.opCode" /></el-form-item>
          <el-form-item label="工作中心" prop="workCenter"><el-input v-model="operation.workCenter" /></el-form-item>
          <el-form-item label="设备类型" prop="equipmentType"><el-select v-model="operation.equipmentType" filterable><el-option v-for="type in equipmentTypes" :key="type" :label="type" :value="type" /></el-select></el-form-item>
          <el-form-item label="主设备"><el-input v-model="operation.mainEquipment" /></el-form-item>
          <el-form-item label="标准工时" prop="stdHours"><el-input-number v-model="operation.stdHours" :min="0.001" :precision="3" /></el-form-item>
          <el-form-item label="工时单位" prop="hourUnit"><el-select v-model="operation.hourUnit"><el-option v-for="unit in ['h/件','h/批','h/炉']" :key="unit" :label="unit" :value="unit" /></el-select></el-form-item>
          <el-form-item label="检验方式" prop="inspectMethod"><el-input v-model="operation.inspectMethod" /></el-form-item>
          <el-form-item label="关键工序"><el-switch v-model="operation.keyOp" /></el-form-item>
        </div>
        <el-form-item label="参数说明"><el-input v-model="operation.remark" type="textarea" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="operationDialog = false">取消</el-button><el-button type="primary" :loading="saving" @click="saveOperation">保存工序</el-button></template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import KpiRow from '@/components/KpiRow.vue'
import DataPanel from '@/components/DataPanel.vue'
import { orderApi } from '@/api/order'
import { useUserStore } from '@/store/user'
const user = useUserStore()
const canManage = computed(() => user.hasRole('PLANNER') || user.hasRole('SUPERVISOR'))
const canApprove = computed(() => user.hasRole('SUPERVISOR'))

const loading = ref(false)
const saving = ref(false)
const routeRows = ref([])
const opRows = ref([])
const current = ref(null)
const revisionDialog=ref(false),revisionRows=ref([]),selectedRevision=ref(null),comparisonRows=ref([]),revisionNote=ref('')
async function reviseRoute() {
  try {
    const {value:versionNo}=await ElMessageBox.prompt('请输入新版本号','修订路线',{inputValidator:v=>!!v?.trim()||'请填写版本号'})
    const {value:reason}=await ElMessageBox.prompt('请输入修订原因；修订后须重新审批生效。','修订原因',{inputType:'textarea',inputValidator:v=>!!v?.trim()||'请填写修订原因'})
    await orderApi.reviseRoute(current.value.routeCode,{versionNo,reason});ElMessage.success('已归档原版本，当前版本进入拟制');await reload()
  }catch(e) {}
}
async function showRevisions() {
  try {const res=await orderApi.listRouteRevision(current.value.routeCode);revisionRows.value=res.data||[];selectedRevision.value=revisionRows.value[0]?.id||null;compareRevision();revisionDialog.value=true}catch(e) {}
}
function compareRevision() {
  const historical=revisionRows.value.find(r=>r.id===selectedRevision.value);comparisonRows.value=[];revisionNote.value=''
  if(!historical)return
  const snapshot=JSON.parse(historical.payload);revisionNote.value=`${historical.versionNo} → ${current.value.versionNo} · ${snapshot.operator||''} · ${snapshot.reason||''}`
  const oldOps=snapshot.operations||[],newOps=opRows.value
  const fields={opName:'名称',opCode:'编码',workCenter:'工作中心',equipmentType:'设备类型',mainEquipment:'主设备',stdHours:'标准工时',hourUnit:'单位',inspectMethod:'检验方式',keyOp:'关键工序',remark:'参数说明'}
  for(const seq of [...new Set([...oldOps,...newOps].map(o=>o.opSeq))].sort((a,b)=>a-b)) {
    const before=oldOps.find(o=>o.opSeq===seq),after=newOps.find(o=>o.opSeq===seq)
    if(!before||!after){comparisonRows.value.push({opSeq:seq,field:before?'移除工序':'新增工序',before:before?.opName||'—',after:after?.opName||'—'});continue}
    for(const [key,label] of Object.entries(fields))if(String(before[key]??'')!==String(after[key]??''))comparisonRows.value.push({opSeq:seq,field:label,before:String(before[key]??'—'),after:String(after[key]??'—')})
  }
  if(!comparisonRows.value.length)revisionNote.value+=' · 工序参数无变化'
}
const categories = ref([])
const equipmentTypes = ref([])
const operationDialog = ref(false)
const operationEditing = ref(false)
const operationRef = ref(null)
const operation = reactive({})
const operationRules = Object.fromEntries(['opSeq','opName','workCenter','equipmentType','stdHours','hourUnit','inspectMethod'].map(k => [k, [{ required: true, message: '请填写此项', trigger: 'blur' }]]))

const createDialog = ref(false)
const formRef = ref(null)
const form = reactive({ routeCode: '', routeName: '', partCategoryCode: '', versionNo: 'A.1' })
const formRules = {
  partCategoryCode: [{ required: true, message: '请选择适用分类', trigger: 'change' }],
  routeName: [{ required: true, message: '请输入路线名称', trigger: 'blur' }]
}

const kpiCards = computed(() => {
  const total = routeRows.value.length
  const active = routeRows.value.filter((r) => r.status === '已生效').length
  const pending = routeRows.value.filter((r) => r.status === '待审批').length
  const ops = opRows.value.length
  return [
    { label: '工艺路线', value: total, unit: '条', tone: 'blue' },
    { label: '已生效', value: active, unit: '条', tone: 'green' },
    { label: '待审批', value: pending, unit: '条', tone: 'amber' },
    { label: '当前路线工序数', value: ops, unit: '道', tone: 'purple' }
  ]
})

function statusTag(s) {
  return { 拟制: 'info', 待审批: 'warning', 已生效: 'success', 已停用: 'info', 已废弃: 'danger' }[s] || 'info'
}

async function reload() {
  loading.value = true
  try {
    const res = await orderApi.pageRoute({ page: 1, size: 100 })
    routeRows.value = (res.data && res.data.records) || res.data || []
    if (routeRows.value.length) await selectRoute(routeRows.value.find(r => r.routeCode === current.value?.routeCode) || routeRows.value[0])
    else { current.value = null; opRows.value = [] }
  } catch (e) {
    routeRows.value = []
  } finally {
    loading.value = false
  }
}

async function selectRoute(row) {
  current.value = row
  try {
    const res = await orderApi.listRouteOperation(row.routeCode)
    opRows.value = res.data || []
  } catch (e) {
    opRows.value = []
  }
}

async function onApprove(row) {
  try {
    await orderApi.approveRoute(row.routeCode, {})
    ElMessage.success('工艺路线已审批生效')
    reload()
  } catch (e) { /* 拦截器已提示 */ }
}

async function onSubmit() {
  if (!formRef.value) return
  await formRef.value.validate(async (valid) => {
    if (!valid) return
    saving.value = true
    try {
      await orderApi.createRoute({ ...form })
      ElMessage.success('已保存')
      createDialog.value = false
      reload()
    } catch (e) { /* 拦截器已提示 */ } finally {
      saving.value = false
    }
  })
}

function openOperation(row) {
  operationEditing.value = !!row
  Object.assign(operation, { opSeq: Math.max(0, ...opRows.value.map(r => r.opSeq)) + 10, opName: '', opCode: '', workCenter: '', equipmentType: '', mainEquipment: '', stdHours: 1, hourUnit: 'h/件', inspectMethod: '首件检', keyOp: false, tempRecord: false, remark: '' }, row || {})
  operationDialog.value = true
}

async function saveOperation() {
  try {
  if (!await operationRef.value.validate().catch(() => false)) return
  saving.value = true
  try {
    if (operationEditing.value) await orderApi.updateRouteOperation(current.value.routeCode, operation.opSeq, { ...operation })
    else await orderApi.addRouteOperation(current.value.routeCode, { ...operation })
    operationDialog.value = false
    ElMessage.success('工序已保存')
    await selectRoute(current.value)
  } finally { saving.value = false }

  } catch (e) { /* 请求拦截器已展示错误 */ }
}

async function submitRoute(row) {
  try { await orderApi.submitRoute(row.routeCode); ElMessage.success('已提交审批'); reload()
  } catch (e) { /* 请求拦截器已展示错误 */ }
}
async function rejectRoute(row) {
  try { await orderApi.rejectRoute(row.routeCode); reload()
  } catch (e) { /* 请求拦截器已展示错误 */ }
}
async function disableRoute(row) {
  try { await orderApi.disableRoute(row.routeCode); ElMessage.success('路线已停用'); reload()
  } catch (e) { /* 请求拦截器已展示错误 */ }
}
async function reopenRoute(row) {
  try { await orderApi.reopenRoute(row.routeCode); ElMessage.success('路线已启封'); reload()
  } catch (e) { /* 请求拦截器已展示错误 */ }
}

onMounted(async () => {
  reload()
  const [category, equipment] = await Promise.all([orderApi.listPartCategory(), orderApi.listEquipmentResources()])
  const walk = nodes => nodes.forEach(n => { categories.value.push(n); if (n.children) walk(n.children) })
  walk(category.data || [])
  equipmentTypes.value = [...new Set((equipment.data || []).map(e => e.equipmentType))]
})
</script>

<style scoped>
.two-col { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1.35fr); gap: 14px; align-items: start; }
.two-col > * { min-width: 0; }
.form-grid { display: grid; grid-template-columns: 1fr 1fr; column-gap: 18px; }
.route-toolbar { display: flex; gap: 10px; align-items: center; margin-bottom: 12px; }
.route-toolbar span { font-size: 12px; color: var(--ink-3); }
</style>
