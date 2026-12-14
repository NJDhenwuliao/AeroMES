<template>
  <div>
    <KpiRow :cards="kpiCards" />

    <div class="filter-bar">
      <el-input v-model="query.keyword" placeholder="领料单号 / 工单号" clearable style="width: 220px" @keyup.enter="search" />
      <el-select v-model="query.status" placeholder="单据状态" clearable style="width: 130px">
        <el-option v-for="s in statusOptions" :key="s" :label="s" :value="s" />
      </el-select>
      <el-select v-model="query.warehouseCode" placeholder="仓库" clearable style="width: 140px">
        <el-option v-for="w in warehouses" :key="w" :label="w" :value="w" />
      </el-select>
      <el-button type="primary" @click="search">查询</el-button>
      <el-button @click="onReset">重置</el-button>
      <div class="flex-1"></div>
      <el-button v-if="canIssue" type="primary" plain @click="openCreate">新建领料单</el-button>
    </div>

    <div class="two-col">
      <DataPanel
        title="领料单"
        :count="rows.length"
        :data="rows"
        :loading="loading"
        show-pager :total="pagination.total" :page="pagination.page" :size="pagination.size"
        @page-change="changePage" @size-change="changeSize"
        :row-class-name="onRowClick"
        @row-click="selectRow"
        empty-text="没有符合条件的领料单"
      >
        <el-table-column prop="issueNo" label="领料单号" width="160" />
        <el-table-column prop="woNo" label="关联工单" width="160" />
        <el-table-column prop="opSeq" label="工序" width="70" align="center" />
        <el-table-column prop="issuer" label="领料人" width="80" />
        <el-table-column prop="warehouseCode" label="仓库" width="90" />
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.status)" size="small" effect="light">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="230" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click.stop="selectRow(row)">明细</el-button>
            <el-button v-if="canIssue && ['新建', '已驳回'].includes(row.status)" link type="primary" size="small" @click.stop="editQuantity(row)">改量</el-button>
            <el-button v-if="canIssue && row.status === '新建'" link type="primary" size="small" @click.stop="onIssueSubmit(row)">提交</el-button>
            <el-button v-if="canWarehouse && row.status === '已提交'" link type="danger" size="small" @click.stop="onReject(row)">驳回</el-button>
            <el-button v-if="canWarehouse && row.status === '已发料'" link type="primary" size="small" @click.stop="onClose(row)">核销</el-button>
            <el-button
              v-if="canWarehouse && row.status === '已提交'"
              link
              type="success"
              size="small"
              @click.stop="onApprove(row)"
            >审批</el-button>
            <el-button
              v-if="canWarehouse && row.status === '已审批'"
              link
              type="warning"
              size="small"
              @click.stop="onDeliver(row)"
            >发料</el-button>
          </template>
        </el-table-column>
      </DataPanel>

      <div>
        <DataPanel
          title="明细行"
          :count="lineRows.length"
          :data="lineRows"
          empty-text="请在左侧选择一张领料单"
        >
          <el-table-column prop="lineNo" label="#" width="50" align="center" />
          <el-table-column prop="materialCode" label="物料编码" width="130" />
          <el-table-column prop="demandQty" label="本次需求" width="100" align="right" />
          <el-table-column prop="applyQty" label="申请数量" width="100" align="right" />
          <el-table-column prop="issuedQty" label="实发数量" width="100" align="right" />
          <el-table-column label="校验" width="90" align="center">
            <template #default="{ row }">
              <el-tag :type="checkTag(row.checkResult)" size="small">{{ row.checkResult || '-' }}</el-tag>
            </template>
          </el-table-column>
        </DataPanel>

        <DataPanel title="库存台账（低于安全库存标红）" :data="inventoryRows" :count="inventoryRows.length" :row-class-name="stockRowClass">
          <el-table-column prop="materialCode" label="物料编码" width="130" />
          <el-table-column prop="materialName" label="物料名称" min-width="160" show-overflow-tooltip />
          <el-table-column prop="warehouseCode" label="仓库" width="90" />
          <el-table-column prop="onHandQty" label="现有库存" width="100" align="right" />
          <el-table-column prop="lockedQty" label="已锁定" width="90" align="right" />
          <el-table-column prop="safetyStock" label="安全库存" width="100" align="right" />
          <el-table-column prop="unit" label="单位" width="60" align="center" />
        </DataPanel>
      </div>
    </div>

    <el-dialog v-model="deliveryDialog" title="分批发料" width="640px">
      <el-alert title="填写发料后的累计实发数；可分批发料，相同累计数量重试不会重复扣库。" type="info" :closable="false" />
      <el-table :data="deliveryLines"><el-table-column prop="materialCode" label="物料" /><el-table-column prop="applyQty" label="审批量" width="90" /><el-table-column prop="previousQty" label="已发量" width="90" /><el-table-column label="累计实发" width="190"><template #default="{row}"><el-input-number v-model="row.issuedQty" :min="row.previousQty" :max="Number(row.applyQty)" :precision="4" /></template></el-table-column></el-table>
      <template #footer><el-button @click="deliveryDialog=false">取消</el-button><el-button type="primary" @click="submitDelivery">确认发料</el-button></template>
    </el-dialog>
    <el-dialog v-model="createDialog" :title="editingIssue ? '补正领料数量' : '新建领料单'" width="720px">
      <el-form :model="form" :rules="formRules" ref="formRef" label-width="100px">
        <div class="form-grid">
          <el-form-item label="关联工单" prop="woNo">
            <el-input v-model="form.woNo" :disabled="!!editingIssue" placeholder="已下达工单号" />
          </el-form-item>
          <el-form-item label="工序号">
            <el-input-number v-model="form.opSeq" :min="10" :step="10" style="width: 100%" />
          </el-form-item>
          <el-form-item label="领料人" prop="issuer">
            <el-input v-model="form.issuer" />
          </el-form-item>
          <el-form-item label="班组">
            <el-input v-model="form.team" />
          </el-form-item>
          <el-form-item label="领料日期" prop="issueDate">
            <el-date-picker v-model="form.issueDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
          </el-form-item>
          <el-form-item label="仓库" prop="warehouseCode">
            <el-select v-model="form.warehouseCode" :disabled="!!editingIssue" style="width: 100%">
              <el-option v-for="w in warehouses" :key="w" :label="w" :value="w" />
            </el-select>
          </el-form-item>
        </div>
        <el-form-item label="领料明细">
          <div class="line-editor">
            <el-button v-if="!editingIssue" size="small" @click="loadFeeding">按工单载入投料清单</el-button>
            <div v-for="(l, i) in form.lines" :key="i" class="line-row">
              <el-input v-model="l.materialCode" :disabled="!!editingIssue" placeholder="物料编码" style="width: 160px" />
              <el-input-number v-model="l.applyQty" :min="0" :precision="4" placeholder="申请数量" style="width: 150px" />
              <el-button v-if="!editingIssue" link type="danger" @click="form.lines.splice(i, 1)">删除</el-button>
            </div>
            <el-button v-if="!editingIssue" link type="primary" @click="form.lines.push({ materialCode: '', applyQty: 0 })">+ 添加一行</el-button>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="onSubmit">保存领料单</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import KpiRow from '@/components/KpiRow.vue'
import DataPanel from '@/components/DataPanel.vue'
import { materialApi } from '@/api/material'
import { useUserStore } from '@/store/user'
const user = useUserStore()
const canWarehouse = computed(() => user.hasRole('WAREHOUSE'))
const canIssue = computed(() => ['WAREHOUSE', 'TEAM_LEADER', 'OPERATOR'].some(role => user.hasRole(role)))
const pagination = reactive({ page: 1, size: 20, total: 0 })

const loading = ref(false)
const saving = ref(false)
const rows = ref([])
const lineRows = ref([])
const inventoryRows = ref([])
const warehouses = ref([])
const statusOptions = ['新建', '已提交', '已审批', '已发料', '已关闭', '已驳回']

const query = reactive({ keyword: '', status: '', warehouseCode: '' })
const selected = ref(null)

const createDialog = ref(false)
const editingIssue = ref('')
const formRef = ref(null)
const form = reactive({
  woNo: '', opSeq: 10, issuer: '', team: '', issueDate: '', warehouseCode: 'WH-A01',
  lines: [{ materialCode: '', applyQty: 0 }]
})
const formRules = {
  woNo: [{ required: true, message: '请输入关联工单', trigger: 'blur' }],
  issuer: [{ required: true, message: '请输入领料人', trigger: 'blur' }],
  issueDate: [{ required: true, message: '请选择领料日期', trigger: 'change' }],
  warehouseCode: [{ required: true, message: '请选择仓库', trigger: 'change' }]
}

const kpiCards = computed(() => {
  const total = rows.value.length
  const pending = rows.value.filter((r) => r.status === '已提交').length
  const issued = rows.value.filter((r) => r.status === '已发料').length
  const risky = inventoryRows.value.filter((r) => r.belowSafety).length
  return [
    { label: '筛选结果', value: pagination.total, unit: '张', tone: 'blue' },
    { label: '本页待审批', value: pending, unit: '张', tone: 'amber' },
    { label: '本页已发料', value: issued, unit: '张', tone: 'green' },
    { label: '台账低于安全库存', value: risky, unit: '项', tone: 'red' }
  ]
})

function statusTag(s) {
  return { 新建: 'info', 已提交: 'warning', 已审批: 'primary', 已发料: 'success', 已关闭: 'info', 已驳回: 'danger' }[s] || 'info'
}
function checkTag(r) {
  return { 可发: 'success', 触预警: 'warning', 超库存: 'danger' }[r] || 'info'
}
function stockRowClass({ row }) {
  return row.belowSafety ? 'row-risk-red' : ''
}
function onRowClick({ row }) {
  return selected.value && selected.value.issueNo === row.issueNo ? 'row-active' : ''
}

async function reload() {
  loading.value = true
  try {
    const res = await materialApi.pageIssue({ page: pagination.page, size: pagination.size, ...query })
    pagination.total = res.data?.total || 0
    rows.value = (res.data && res.data.records) || res.data || []
    if (rows.value.length) selectRow(rows.value.find(r => r.issueNo === selected.value?.issueNo) || rows.value[0])
    else { selected.value = null; lineRows.value = [] }
  } catch (e) {
    rows.value = []
  } finally {
    loading.value = false
  }
}

async function selectRow(row) {
  selected.value = row
  try {
    const res = await materialApi.listIssueLine(row.issueNo)
    lineRows.value = res.data || []
  } catch (e) {
    lineRows.value = []
  }
}

async function loadInventory() {
  try {
    const res = await materialApi.pageInventory({ page: 1, size: 100 })
    inventoryRows.value = (res.data && res.data.records) || res.data || []
  } catch (e) {
    inventoryRows.value = []
  }
}

function onReset() {
  pagination.page = 1
  query.keyword = ''
  query.status = ''
  query.warehouseCode = ''
  reload()
}

function search() { pagination.page = 1; reload() }

function changePage(page) { pagination.page = page; reload() }
function changeSize(size) { pagination.size = size; pagination.page = 1; reload() }

function openCreate() {
  editingIssue.value = ''
  Object.assign(form, {
    woNo: '', opSeq: 10, issuer: '', team: '', issueDate: new Date().toLocaleDateString('en-CA'), warehouseCode: warehouses.value[0] || '',
    lines: [{ materialCode: '', applyQty: 0 }]
  })
  createDialog.value = true
}

async function onSubmit() {
  if (!formRef.value) return
  await formRef.value.validate(async (valid) => {
    if (!valid) return
    const lines = form.lines.filter((l) => l.materialCode && l.applyQty > 0)
    if (!lines.length) {
      ElMessage.warning('请至少填写一行领料明细')
      return
    }
    saving.value = true
    try {
      if (editingIssue.value) await materialApi.changeIssueQuantity(editingIssue.value, { lines })
      else await materialApi.createIssue({ ...form, lines })
      ElMessage.success('领料单已保存，请提交审批')
      createDialog.value = false
      reload()
    } catch (e) {
      /* 拦截器已提示 */
    } finally {
      saving.value = false
    }
  })
}

async function onApprove(row) {
  try {
    await ElMessageBox.confirm(`审批领料单 ${row.issueNo}？审批通过后，由仓库确认发料时扣减库存。`, '审批确认', {
      confirmButtonText: '通过', cancelButtonText: '取消', type: 'warning'
    })
    await materialApi.approveIssue(row.issueNo)
    ElMessage.success('已审批')
    reload()
    loadInventory()
  } catch (e) { /* 取消或失败 */ }
}

async function onIssueSubmit(row) {
  try {
  await materialApi.submitIssue(row.issueNo)
  ElMessage.success('已提交审批')
  reload()

  } catch (e) { /* 请求拦截器已展示错误 */ }
}

async function editQuantity(row) {
  try {
  const response = await materialApi.listIssueLine(row.issueNo)
  editingIssue.value = row.issueNo
  Object.assign(form, row, { lines: (response.data || []).map(l => ({ materialCode: l.materialCode, applyQty: Number(l.applyQty) })) })
  createDialog.value = true

  } catch (e) { /* 请求拦截器已展示错误 */ }
}

async function onReject(row) {
  try {
    const { value } = await ElMessageBox.prompt('请输入驳回原因', '驳回领料单', { inputPattern: /\S+/, inputErrorMessage: '原因不能为空' })
    await materialApi.rejectIssue(row.issueNo, { rejectReason: value })
    reload()
  } catch (e) { /* 已提示 */ }
}

async function onClose(row) {
  try {
  await materialApi.closeIssue(row.issueNo)
  ElMessage.success('领料单已核销')
  reload()

  } catch (e) { /* 请求拦截器已展示错误 */ }
}

async function loadFeeding() {
  try {
  if (!form.woNo) return ElMessage.warning('请先填写工单号')
  const response = await materialApi.listFeedingList(form.woNo)
  form.lines = (response.data || []).filter(f => Number(f.quotaQty) > Number(f.issuedQty || 0)).map(f => ({ materialCode: f.materialCode, applyQty: Number(f.quotaQty) - Number(f.issuedQty || 0) }))
  if (!form.lines.length) ElMessage.info('该工单没有未领投料；请确认工单已展开需求并下达')

  } catch (e) { /* 请求拦截器已展示错误 */ }
}

const deliveryDialog=ref(false)
const deliveryLines=ref([])
const deliveryIssue=ref('')
async function onDeliver(row) {
  try {
    const res=await materialApi.listIssueLine(row.issueNo)
    deliveryLines.value=(res.data||[]).map(l=>({...l,previousQty:Number(l.issuedQty),issuedQty:Number(l.applyQty)}))
    deliveryIssue.value=row.issueNo
    deliveryDialog.value=true
  } catch(e) {}
}
async function submitDelivery(){try{await materialApi.deliverIssue(deliveryIssue.value,{lines:deliveryLines.value.map(l=>({lineNo:l.lineNo,materialCode:l.materialCode,issuedQty:l.issuedQty}))});deliveryDialog.value=false;ElMessage.success('发料完成，库存已更新');reload();loadInventory()}catch(e){}}

onMounted(async () => {
  reload()
  loadInventory()
  warehouses.value = (await materialApi.listWarehouseOptions()).data || []
})
</script>

<style scoped>
.two-col { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: 14px; align-items: start; }
.two-col > * { min-width: 0; }
.filter-bar { display: flex; align-items: center; gap: 8px; margin-bottom: 12px; background: #fff; border: 1px solid var(--line); border-radius: 8px; padding: 10px 12px; }
.flex-1 { flex: 1; }
.form-grid { display: grid; grid-template-columns: 1fr 1fr; column-gap: 18px; }
.line-editor { width: 100%; }
.line-row { display: flex; align-items: center; gap: 8px; margin-bottom: 6px; }
:deep(.row-risk-red) { background: #fdecea !important; }
:deep(.row-active) { background: #eaf2fa !important; }
</style>
