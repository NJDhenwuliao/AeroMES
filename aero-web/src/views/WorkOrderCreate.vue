<template>
  <div>
    <KpiRow :cards="kpiCards" />

    <div class="filter-bar">
      <el-input
        v-model="query.keyword"
        placeholder="工单号 / 零件编码"
        clearable
        style="width: 220px"
        @keyup.enter="search"
      />
      <el-select v-model="query.status" placeholder="工单状态" clearable style="width: 140px">
        <el-option v-for="s in statusOptions" :key="s" :label="s" :value="s" />
      </el-select>
      <el-select v-model="query.workshop" placeholder="车间" clearable style="width: 160px">
        <el-option v-for="w in workshopOptions" :key="w" :label="w" :value="w" />
      </el-select>
      <el-button type="primary" @click="search">查询</el-button>
      <el-button @click="onReset">重置</el-button>
      <div class="flex-1"></div>
      <el-button v-if="canManage" type="primary" plain @click="openCreate">创建工单</el-button>
    </div>

    <DataPanel
      title="生产工单"
      :count="rows.length"
      :data="rows"
      :loading="loading"
      show-pager :total="pagination.total" :page="pagination.page" :size="pagination.size"
      @page-change="changePage" @size-change="changeSize"
      :row-class-name="riskRowClass"
      empty-text="没有符合条件的工单"
    >
      <el-table-column prop="woNo" label="工单号" width="160" fixed />
      <el-table-column prop="partNo" label="零件" width="100" />
      <el-table-column prop="planQty" label="计划数量" width="90" align="right" />
      <el-table-column label="已完工" width="100" align="right">
        <template #default="{ row }">
          {{ row.doneQty }} / {{ row.planQty }}
        </template>
      </el-table-column>
      <el-table-column label="进度" width="130">
        <template #default="{ row }">
          <el-progress
            :percentage="progressOf(row)"
            :stroke-width="12"
            :color="progressColor(row)"
            :format="(p) => p + '%'"
          />
        </template>
      </el-table-column>
      <el-table-column prop="workshop" label="车间" width="140" show-overflow-tooltip />
      <el-table-column label="计划完工" width="110" align="center">
        <template #default="{ row }">{{ row.planEndDate }}</template>
      </el-table-column>
      <el-table-column label="优先级" width="80" align="center">
        <template #default="{ row }">
          <el-tag :type="priorityTag(row.priority)" size="small" effect="plain">{{ row.priority }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="风险" width="70" align="center">
        <template #default="{ row }">
          <span class="risk-dot" :class="'risk-' + riskKey(row.riskLevel)"></span>
          {{ row.riskLevel }}
        </template>
      </el-table-column>
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="statusTag(row.status)" size="small" effect="light">{{ row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="300" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="openDetail(row)">详情</el-button>
          <el-button v-if="canApprove && row.status==='投产中'" link type="warning" @click="changeLifecycle(row,'hold')">暂停</el-button>
          <el-button v-if="canApprove && row.status==='暂停'" link type="primary" @click="changeLifecycle(row,'resume')">恢复</el-button>
          <el-button v-if="canApprove && row.status==='已完工'" link type="success" @click="changeLifecycle(row,'close')">关闭</el-button>
          <el-button v-if="canManage && row.status === '拟制'" link type="primary" size="small" @click="onExpand(row)">展开需求</el-button>
          <el-button v-if="canManage && row.status === '拟制'" link type="success" size="small" @click="onSubmitApproval(row)">提交审批</el-button>
          <el-button v-if="canApprove && row.status === '待下达'" link type="warning" size="small" @click="returnDraft(row)">退回</el-button>
          <el-button
            v-if="canApprove && row.status === '待下达'"
            link
            type="success"
            size="small"
            @click="onRelease(row)"
          >下达</el-button>
          <el-button
            v-if="canManage && ['拟制', '待下达'].includes(row.status)"
            link
            type="danger"
            size="small"
            @click="onTerminate(row)"
          >取消</el-button>
        </template>
      </el-table-column>
    </DataPanel>

    <!-- 创建工单 + 物料展开 -->
    <el-dialog v-model="createDialog" title="创建生产工单" width="880px" top="6vh">
      <el-form :model="form" :rules="formRules" ref="formRef" label-width="110px">
        <div class="form-grid">
          <el-form-item label="零件" prop="partNo">
            <el-select
              v-model="form.partNo"
              filterable
              placeholder="选择已发布的零件"
              style="width: 100%"
              @change="onPartChange"
            >
              <el-option
                v-for="p in partOptions"
                :key="p.partNo"
                :label="p.partNo + ' ' + p.partName"
                :value="p.partNo"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="计划数量" prop="planQty">
            <el-input-number v-model="form.planQty" :min="1" :precision="0" :step="10" style="width: 100%" @change="onPartChange(form.partNo)" />
          </el-form-item>
          <el-form-item label="计划开工日" prop="planStartDate">
            <el-date-picker v-model="form.planStartDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
          </el-form-item>
          <el-form-item label="计划完工日" prop="planEndDate">
            <el-date-picker v-model="form.planEndDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
          </el-form-item>
          <el-form-item label="车间" prop="workshop">
            <el-select v-model="form.workshop" filterable allow-create style="width: 100%">
              <el-option v-for="w in workshopOptions" :key="w" :label="w" :value="w" />
            </el-select>
          </el-form-item>
          <el-form-item label="优先级">
            <el-select v-model="form.priority" style="width: 100%">
              <el-option v-for="p in ['极高', '高', '中', '低']" :key="p" :label="p" :value="p" />
            </el-select>
          </el-form-item>
          <el-form-item label="工艺路线">
            <el-select v-model="form.routeCode" filterable style="width: 100%">
              <el-option v-for="r in routeOptions" :key="r.routeCode" :label="r.routeCode + ' ' + r.routeName" :value="r.routeCode" />
            </el-select>
          </el-form-item>
          <el-form-item label="来源订单">
            <el-select v-model="form.sourceOrderNo" filterable clearable placeholder="可选；不选则手工编制" @change="selectSalesOrder">
              <el-option v-for="s in salesOrders" :key="s.orderNo" :label="`${s.orderNo} · ${s.partNo} · ${s.plannedQty}件`" :value="s.orderNo" />
            </el-select>
          </el-form-item>
        </div>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>

      <!-- 物料需求预览 -->
      <div v-if="demandPreview.length" class="preview-block">
        <div class="drawer-title">
          物料需求预览（库存齐套以下达时校验为准）
          <span class="preview-hint">需求量 = 单位用量 × 计划数量 × (1 + 损耗率)</span>
        </div>
        <el-table :data="demandPreview" size="small" border max-height="260">
          <el-table-column prop="materialCode" label="物料编码" width="130" />
          <el-table-column prop="materialName" label="物料名称" min-width="170" />
          <el-table-column prop="perQty" label="单位用量" width="90" align="right" />
          <el-table-column prop="lossRate" label="损耗率" width="80" align="right" />
          <el-table-column prop="demandQty" label="需求量" width="110" align="right" />
          <el-table-column label="齐套" width="80" align="center">
            <template #default="{ row }">
              <el-tag :type="kitTag(row.kitFlag)" size="small">{{ row.kitFlag || '待算' }}</el-tag>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <template #footer>
        <el-button @click="createDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="onSubmit">保存拟制工单</el-button>
      </template>
    </el-dialog>

    <!-- 详情 -->
    <el-drawer v-model="drawer" title="工单详情" size="720px">
      <template v-if="current">
        <el-descriptions :column="3" border size="small">
          <el-descriptions-item label="工单号">{{ current.woNo }}</el-descriptions-item>
          <el-descriptions-item label="零件">{{ current.partNo }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ current.status }}</el-descriptions-item>
          <el-descriptions-item label="计划数量">{{ current.planQty }}</el-descriptions-item>
          <el-descriptions-item label="已完工">{{ current.doneQty }}</el-descriptions-item>
          <el-descriptions-item label="当前工序">{{ current.currentOpSeq }}</el-descriptions-item>
          <el-descriptions-item label="车间">{{ current.workshop }}</el-descriptions-item>
          <el-descriptions-item label="产线">{{ current.productionLine }}</el-descriptions-item>
          <el-descriptions-item label="来源订单">{{ current.sourceOrderNo }}</el-descriptions-item>
        </el-descriptions>
        <p class="unit-hint">编制版本：零件 {{ snapshot?.part_version || '历史工单未记录' }} / 路线 {{ snapshot?.route_version || '历史工单未记录' }}；当前齐套率 {{ kitRate }}%</p>
        <div class="drawer-title">物料需求</div>
        <el-table :data="demandRows" size="small" border>
          <el-table-column prop="materialCode" label="物料编码" />
          <el-table-column prop="demandQty" label="需求量" />
          <el-table-column prop="availQty" label="展开时可用量" />
          <el-table-column prop="kitFlag" label="展开时齐套情况" />
          <el-table-column label="缺口量"><template #default="{ row }">{{ Math.max(0, Number(row.demandQty) - Number(row.availQty)).toFixed(4) }}</template></el-table-column>
        </el-table>

        <div class="drawer-title">工序明细</div>
        <el-table :data="operationRows" size="small" border>
          <el-table-column prop="opSeq" label="工序号" width="70" align="center" />
          <el-table-column prop="opName" label="工序名称" min-width="120" />
          <el-table-column prop="planHours" label="计划工时" width="90" align="right" />
          <el-table-column prop="actualHours" label="实耗工时" width="90" align="right" />
          <el-table-column prop="assigneeName" label="承做" width="80" />
          <el-table-column label="关键" width="60" align="center">
            <template #default="{ row }">
              <el-tag v-if="row.keyOp" type="danger" size="small" effect="plain">关键</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="90" align="center">
            <template #default="{ row }">
              <el-tag :type="opStatusTag(row.status)" size="small" effect="light">{{ row.status }}</el-tag>
            </template>
          </el-table-column>
        </el-table>
      </template>
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import KpiRow from '@/components/KpiRow.vue'
import DataPanel from '@/components/DataPanel.vue'
import { orderApi } from '@/api/order'
import { materialApi } from '@/api/material'
import { useUserStore } from '@/store/user'
const user = useUserStore()
const canApprove = computed(() => user.hasRole('SUPERVISOR'))
const canManage = computed(() => user.hasRole('PLANNER') || user.hasRole('SUPERVISOR'))
const pagination = reactive({ page: 1, size: 20, total: 0 })

const loading = ref(false)
const saving = ref(false)
const rows = ref([])
const partOptions = ref([])
const routeOptions = ref([])
const workshopOptions = ref(['W01 精铸车间', 'W02 叶片车间', 'W03 机加车间', 'W04 钛合金车间', 'W05 装配车间'])
const statusOptions = ['拟制', '待下达', '已下达', '投产中', '暂停', '已完工', '已关闭', '已取消']

const query = reactive({ keyword: '', status: '', workshop: '' })

const drawer = ref(false)
const current = ref(null)
const operationRows = ref([])
const demandRows = ref([])
const snapshot = ref(null)
const kitRate = ref(0)
const salesOrders = ref([])

const createDialog = ref(false)
const formRef = ref(null)
const demandPreview = ref([])
const form = reactive({
  partNo: '', planQty: 30, planStartDate: '', planEndDate: '',
  workshop: 'W03 机加车间', priority: '中', routeCode: '', sourceOrderNo: '', remark: ''
})
const formRules = {
  partNo: [{ required: true, message: '请选择零件', trigger: 'change' }],
  planQty: [{ required: true, message: '请输入计划数量', trigger: 'blur' }],
  planStartDate: [{ required: true, message: '请选择计划开工日', trigger: 'change' }],
  planEndDate: [{ required: true, message: '请选择计划完工日', trigger: 'change' }],
  workshop: [{ required: true, message: '请选择车间', trigger: 'change' }]
}

const kpiCards = computed(() => {
  const total = rows.value.length
  const running = rows.value.filter((r) => r.status === '投产中').length
  const waiting = rows.value.filter((r) => ['拟制', '待下达'].includes(r.status)).length
  const risk = rows.value.filter((r) => r.riskLevel === '红' || r.riskLevel === '橙').length
  return [
    { label: '筛选结果', value: pagination.total, unit: '单', tone: 'blue' },
    { label: '本页投产中', value: running, unit: '单', tone: 'green' },
    { label: '本页拟制 / 待下达', value: waiting, unit: '单', tone: 'amber' },
    { label: '本页中高风险', value: risk, unit: '单', tone: 'red' }
  ]
})

function progressOf(row) {
  if (!row.planQty) return 0
  return Math.min(100, Math.round(((row.doneQty || 0) * 100) / row.planQty))
}
function progressColor(row) {
  const p = progressOf(row)
  if (p >= 100) return '#12876f'
  if (row.riskLevel === '红') return '#c0392b'
  if (row.riskLevel === '橙') return '#b26a00'
  return '#0f4c81'
}
function priorityTag(p) {
  return { 极高: 'danger', 高: 'warning', 中: 'primary', 低: 'info' }[p] || 'info'
}
function statusTag(s) {
  return { 拟制: 'info', 待下达: 'warning', 已下达: 'primary', 投产中: 'success', 暂停: 'danger', 已完工: 'success', 已关闭: 'info', 已取消: 'info' }[s] || 'info'
}
function opStatusTag(s) {
  return {
    待开工: 'info', 已派工: 'primary', 加工中: 'success', 待检验: 'warning',
    已完工: 'success', 已挂起: 'danger', 已终止: 'info'
  }[s] || 'info'
}
function riskKey(l) {
  return { 绿: 'green', 黄: 'yellow', 橙: 'orange', 红: 'red' }[l] || 'green'
}
function riskRowClass({ row }) {
  if (row.riskLevel === '红') return 'row-risk-red'
  if (row.riskLevel === '橙') return 'row-risk-orange'
  return ''
}
function kitTag(k) {
  return { 齐套: 'success', 偏低: 'warning', 缺口: 'danger' }[k] || 'info'
}

async function reload() {
  loading.value = true
  try {
    const res = await orderApi.pageWorkOrder({ page: pagination.page, size: pagination.size, ...query })
    pagination.total = res.data?.total || 0
    rows.value = (res.data && res.data.records) || res.data || []
  } catch (e) {
    rows.value = []
  } finally {
    loading.value = false
  }
}

function onReset() {
  pagination.page = 1
  query.keyword = ''
  query.status = ''
  query.workshop = ''
  reload()
}

function search() { pagination.page = 1; reload() }

function changePage(page) { pagination.page = page; reload() }
function changeSize(size) { pagination.size = size; pagination.page = 1; reload() }

async function openDetail(row) {
  current.value = row
  drawer.value = true
  operationRows.value = []
  demandRows.value = []
  try {
    const res = await orderApi.listWoOperation(row.woNo)
    operationRows.value = res.data || []
    const demand = await materialApi.listDemand(row.woNo)
    demandRows.value = demand.data || []
    const [versionRes, rateRes] = await Promise.all([orderApi.getWoSnapshot(row.woNo), orderApi.getKitRate(row.woNo)])
    snapshot.value = versionRes.data
    kitRate.value = rateRes.data
  } catch (e) {
    /* 允许为空 */
  }
}

async function openCreate() {
  Object.assign(form, {
    partNo: '', planQty: 30, planStartDate: '', planEndDate: '',
    workshop: 'W03 机加车间', priority: '中', routeCode: '', sourceOrderNo: '', remark: ''
  })
  demandPreview.value = []
  createDialog.value = true
  salesOrders.value = (await orderApi.listSalesOrders()).data || []
  {
    try {
      const res = await orderApi.listPartOptions()
      partOptions.value = res.data || []
    } catch (e) {
      partOptions.value = []
    }
  }
  {
    try {
      const res = await orderApi.pageRoute({ page: 1, size: 100, status: '已生效' })
      routeOptions.value = (res.data && res.data.records) || res.data || []
    } catch (e) {
      routeOptions.value = []
    }
  }
}

async function onPartChange(partNo) {
  const p = partOptions.value.find((x) => x.partNo === partNo)
  if (p && p.routeCode) form.routeCode = p.routeCode
  demandPreview.value = []
  if (!partNo) return
  try {
    const res = await orderApi.previewDemand(partNo, form.planQty || 1)
    demandPreview.value = res.data || []
  } catch (e) {
    demandPreview.value = []
  }
}

async function onSubmit() {
  if (!formRef.value) return
  await formRef.value.validate(async (valid) => {
    if (!valid) return
    if (form.planEndDate < form.planStartDate) {
      ElMessage.warning('计划完工日不能早于计划开工日')
      return
    }
    saving.value = true
    try {
      if (form.sourceOrderNo) await orderApi.splitWorkOrder({ ...form })
      else await orderApi.createWorkOrder({ ...form })
      ElMessage.success('工单已保存为拟制，请展开需求后提交审批')
      createDialog.value = false
      reload()
    } catch (e) {
      /* 拦截器已提示 */
    } finally {
      saving.value = false
    }
  })
}

async function onRelease(row) {
  try {
    await orderApi.releaseWorkOrder(row.woNo)
    ElMessage.success('工单已下达')
    reload()
  } catch (e) {
    /* 拦截器已提示 */
  }
}

async function onExpand(row) {
  try {
  const response = await orderApi.expandDemand(row.woNo)
  await openDetail(row)
  demandRows.value = response.data || []
  ElMessage.success('物料需求已展开，投料清单已生成')

  } catch (e) { /* 请求拦截器已展示错误 */ }
}

async function onSubmitApproval(row) {
  try {
  await orderApi.submitWorkOrder(row.woNo)
  ElMessage.success('齐套检查通过，工单待下达')
  reload()

  } catch (e) { /* 请求拦截器已展示错误 */ }
}

async function returnDraft(row) {
  try { await orderApi.returnWorkOrder(row.woNo); ElMessage.success('已退回拟制'); reload()
  } catch (e) { /* 请求拦截器已展示错误 */ }
}
async function selectSalesOrder(orderNo) {
  const order = salesOrders.value.find(s => s.orderNo === orderNo)
  if (!order) return
  form.partNo = order.partNo
  form.planQty = order.plannedQty
  form.planEndDate = order.deliveryDate
  await onPartChange(order.partNo)
}

async function onTerminate(row) {
  try {
    const { value } = await ElMessageBox.prompt('请输入取消原因', '取消工单', {
      confirmButtonText: '取消工单',
      cancelButtonText: '取消',
      inputPlaceholder: '如：图纸改版，原单作废'
    })
    await orderApi.terminateWorkOrder(row.woNo, { reason: value })
    ElMessage.success('工单已取消')
    reload()
  } catch (e) {
    /* 取消或失败 */
  }
}

async function changeLifecycle(row,action){
  try{let reason='';if(action==='hold'){const result=await ElMessageBox.prompt('请输入暂停原因','暂停工单');reason=result.value}
    else await ElMessageBox.confirm(action==='close'?'确认关闭已完工工单？':'确认恢复工单？','工单状态')
    await orderApi.lifecycleWorkOrder(row.woNo,action,{reason});ElMessage.success('工单状态已更新');reload()
  }catch(e){}
}

onMounted(reload)
</script>

<style scoped>
.filter-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 10px 12px;
}
.flex-1 { flex: 1; }
.form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  column-gap: 18px;
}
.drawer-title {
  font-size: 13px;
  font-weight: 700;
  margin: 18px 0 8px;
  color: var(--ink);
  padding-left: 8px;
  border-left: 3px solid var(--blue);
  display: flex;
  align-items: center;
  gap: 10px;
}
.preview-hint {
  font-size: 11px;
  font-weight: 400;
  color: var(--ink-3);
}
.preview-block {
  margin-top: 6px;
  border-top: 1px dashed var(--line);
  padding-top: 6px;
}
.risk-dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  margin-right: 4px;
}
.risk-green { background: #12876f; }
.risk-yellow { background: #d4a017; }
.risk-orange { background: #e07b00; }
.risk-red { background: #c0392b; }
:deep(.row-risk-red) { background: #fdecea !important; }
:deep(.row-risk-orange) { background: #fdf3e2 !important; }
</style>
