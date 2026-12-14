<template>
  <div>
    <KpiRow :cards="kpiCards" />

    <div class="two-col">
      <!-- 左：分类树 -->
      <div class="panel tree-panel">
        <div class="panel-head">
          <div class="panel-title">零件分类</div>
        </div>
        <div class="panel-body">
          <el-tree
            :data="categoryTree"
            :props="{ label: 'categoryName', children: 'children' }"
            node-key="categoryCode"
            default-expand-all
            highlight-current
            :expand-on-click-node="false"
            @node-click="onCategoryClick"
          >
            <template #default="{ data }">
              <span class="tree-node">
                <span>{{ data.categoryName }}</span>
                <span class="tree-count">{{ data.partCount || 0 }}</span>
              </span>
            </template>
          </el-tree>
        </div>
      </div>

      <!-- 右：零件列表 -->
      <div class="right-col">
        <div class="filter-bar">
          <el-input
            v-model="query.keyword"
            placeholder="零件编码 / 名称 / 图号"
            clearable
            style="width: 230px"
            @keyup.enter="search"
          />
          <el-select v-model="query.status" placeholder="状态" clearable style="width: 130px">
            <el-option v-for="s in statusOptions" :key="s" :label="s" :value="s" />
          </el-select>
          <el-button type="primary" @click="search">查询</el-button>
          <el-button @click="onReset">重置</el-button>
          <div class="flex-1"></div>
          <el-button v-if="canManage" type="primary" plain @click="openCreate">新建零件</el-button>
        </div>

        <DataPanel
          title="零件主数据"
          :count="rows.length"
          :data="rows"
          :loading="loading"
          show-pager :total="pagination.total" :page="pagination.page" :size="pagination.size"
          @page-change="changePage" @size-change="changeSize"
          empty-text="没有符合条件的零件"
        >
          <el-table-column prop="partNo" label="零件编码" width="110" fixed />
          <el-table-column prop="partName" label="零件名称" min-width="150" show-overflow-tooltip />
          <el-table-column prop="material" label="材质" width="160" show-overflow-tooltip />
          <el-table-column prop="drawingNo" label="图号" width="110" />
          <el-table-column prop="versionNo" label="版本" width="70" align="center" />
          <el-table-column prop="categoryCode" label="分类" width="100" />
          <el-table-column label="材料定额" width="100" align="right">
            <template #default="{ row }">
              {{ row.quotaKg != null ? row.quotaKg + ' kg' : '-' }}
            </template>
          </el-table-column>
          <el-table-column label="状态" width="90" align="center">
            <template #default="{ row }">
              <el-tag :type="statusTag(row.status)" size="small" effect="light">
                {{ row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="290" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openDetail(row)">详情</el-button>
              <el-button v-if="canManage && ['草稿','已发布'].includes(row.status)" link type="primary" size="small" @click="openEdit(row)">{{ row.status === '已发布' ? '升版' : '编辑' }}</el-button>
              <el-button v-if="canManage && row.status === '草稿'" link type="success" size="small" @click="submitAudit(row)">提交审核</el-button>
              <el-button v-if="canApprove && row.status === '待审核'" link type="warning" size="small" @click="rejectPart(row)">退回</el-button>
              <el-button v-if="canManage && row.status === '已冻结'" link type="primary" size="small" @click="unfreeze(row)">解冻</el-button>
              <el-button v-if="canManage && row.status==='已发布'" link type="danger" @click="voidPart(row)">作废</el-button>
              <el-button
                v-if="canApprove && row.status === '待审核'"
                link
                type="success"
                size="small"
                @click="onPublish(row)"
              >发布</el-button>
              <el-button
                v-if="canManage && row.status === '已发布'"
                link
                type="warning"
                size="small"
                @click="onFreeze(row)"
              >冻结</el-button>
            </template>
          </el-table-column>
        </DataPanel>
      </div>
    </div>

    <!-- 详情抽屉 -->
    <el-drawer v-model="drawer" title="零件详情" size="620px">
      <template v-if="current">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="零件编码">{{ current.partNo }}</el-descriptions-item>
          <el-descriptions-item label="零件名称">{{ current.partName }}</el-descriptions-item>
          <el-descriptions-item label="图号">{{ current.drawingNo }}</el-descriptions-item>
          <el-descriptions-item label="材质">{{ current.material }}</el-descriptions-item>
          <el-descriptions-item label="版本">{{ current.versionNo }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ current.status }}</el-descriptions-item>
          <el-descriptions-item label="毛坯规格">{{ current.blankSpec }}</el-descriptions-item>
          <el-descriptions-item label="制造工艺">{{ current.craftType }}</el-descriptions-item>
          <el-descriptions-item label="材料定额">{{ current.quotaKg }} kg/件</el-descriptions-item>
          <el-descriptions-item label="净重">{{ current.netWeightKg }} kg</el-descriptions-item>
          <el-descriptions-item label="损耗率">{{ current.lossRate }}</el-descriptions-item>
          <el-descriptions-item label="适用机型">{{ current.aircraftType }}</el-descriptions-item>
          <el-descriptions-item label="默认工艺路线">{{ current.routeCode }}</el-descriptions-item>
          <el-descriptions-item label="生效日期">{{ current.effectiveDate }}</el-descriptions-item>
        </el-descriptions>

        <div class="drawer-title">物料清单（BOM）</div>
        <div v-if="canManage && current.status === '草稿'" class="bom-actions">
          <el-button size="small" @click="bomEditing = !bomEditing">{{ bomEditing ? '结束编辑' : '编辑 BOM' }}</el-button>
          <el-button v-if="bomEditing" size="small" @click="bomRows.push({ materialCode: '', materialName: '', perQty: 1, unit: 'kg', lossRate: 0, materialType: '采购件' })">添加物料</el-button>
          <el-button v-if="bomEditing" type="primary" size="small" :loading="saving" @click="saveBom">保存 BOM</el-button>
        </div>
        <template v-if="bomEditing">
          <div v-for="(b, index) in bomRows" :key="index" class="bom-edit-row">
            <el-input v-model="b.materialCode" placeholder="物料编码" />
            <el-input v-model="b.materialName" placeholder="物料名称" />
            <el-input-number v-model="b.perQty" :min="0.0001" :precision="4" title="单位用量" />
            <el-input v-model="b.unit" placeholder="单位" />
            <el-input-number v-model="b.lossRate" :min="0" :max="1" :precision="4" title="损耗率" />
            <el-button link type="danger" @click="bomRows.splice(index, 1)">删除</el-button>
          </div>
          <p class="unit-hint">用量按每件零件填写，损耗率为 0～1 的小数。</p>
        </template>
        <el-table :data="bomRows" size="small" border>
          <el-table-column prop="materialCode" label="物料编码" width="130" />
          <el-table-column prop="materialName" label="物料名称" min-width="160" />
          <el-table-column prop="perQty" label="单位用量" width="90" align="right" />
          <el-table-column prop="unit" label="单位" width="60" align="center" />
          <el-table-column prop="lossRate" label="损耗率" width="80" align="right" />
          <el-table-column prop="materialType" label="类型" width="80" align="center" />
        </el-table>
        <div class="drawer-title">历史版本</div>
        <el-table :data="revisionRows" size="small" border>
          <el-table-column prop="version_no" label="版本" />
          <el-table-column prop="archived_at" label="归档时间" />
        </el-table>

        <div class="drawer-title">审核记录</div>
        <el-table :data="auditRows" size="small" border>
          <el-table-column prop="auditor" label="审核人" width="90" />
          <el-table-column prop="auditResult" label="结论" width="80" align="center" />
          <el-table-column prop="auditTime" label="审核时间" width="160" />
          <el-table-column prop="opinion" label="意见" min-width="200" />
        </el-table>
      </template>
    </el-drawer>

    <!-- 新建零件 -->
    <el-dialog v-model="createDialog" :title="editing ? (form.revise ? '零件升版' : '编辑零件') : '新建零件'" width="620px">
      <el-form :model="form" :rules="formRules" ref="formRef" label-width="110px" size="default">
        <el-form-item label="零件编码">
          <el-input :model-value="form.partNo || '保存时自动生成'" disabled />
        </el-form-item>
        <el-form-item label="零件名称" prop="partName">
          <el-input v-model="form.partName" />
        </el-form-item>
        <el-form-item label="图号" prop="drawingNo">
          <el-input v-model="form.drawingNo" placeholder="如 DWG-10013" />
        </el-form-item>
        <el-form-item label="材质" prop="material">
          <el-input v-model="form.material" placeholder="如 7075-T7351 铝合金" />
        </el-form-item>
        <el-form-item label="所属分类" prop="categoryCode">
          <el-select v-model="form.categoryCode" placeholder="请选择" style="width: 100%">
            <el-option v-for="c in categoryFlat" :key="c.categoryCode" :label="c.categoryName" :value="c.categoryCode" />
          </el-select>
        </el-form-item>
        <el-form-item label="版本号">
          <el-input v-model="form.versionNo" :disabled="editing" placeholder="如 A.1" />
        </el-form-item>
        <el-form-item label="毛坯规格">
          <el-input v-model="form.blankSpec" />
        </el-form-item>
        <el-form-item label="材料定额">
          <el-input-number v-model="form.quotaKg" :precision="4" :step="0.1" :min="0" style="width: 180px" />
          <span class="unit-hint">kg/件</span>
        </el-form-item>
        <el-form-item label="净重">
          <el-input-number v-model="form.netWeightKg" :precision="4" :step="0.1" :min="0" style="width: 180px" />
          <span class="unit-hint">kg</span>
        </el-form-item>
        <el-form-item label="损耗率">
          <el-input-number v-model="form.lossRate" :precision="4" :step="0.001" :min="0" :max="1" style="width: 180px" />
        </el-form-item>
        <el-form-item label="适用机型">
          <el-input v-model="form.aircraftType" placeholder="如 C919" />
        </el-form-item>
        <el-form-item label="工艺路线">
          <el-input v-model="form.routeCode" placeholder="如 RT-10001" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="onSubmit">保存</el-button>
      </template>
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
const pagination = reactive({ page: 1, size: 20, total: 0 })

const loading = ref(false)
const saving = ref(false)
const rows = ref([])
const categoryTree = ref([])
const categoryFlat = ref([])
const statusOptions = ['草稿', '待审核', '已发布', '已冻结', '已作废']

const query = reactive({ keyword: '', status: '', categoryCode: '' })

const drawer = ref(false)
const current = ref(null)
const bomRows = ref([])
const auditRows = ref([])
const revisionRows = ref([])
const bomEditing = ref(false)
const editing = ref(false)

const createDialog = ref(false)
const formRef = ref(null)
const form = reactive({
  partNo: '', partName: '', drawingNo: '', material: '', categoryCode: '',
  versionNo: 'A.1', blankSpec: '', quotaKg: 0, netWeightKg: 0, lossRate: 0.05,
  aircraftType: '', routeCode: ''
})
const formRules = {
  partName: [{ required: true, message: '请输入零件名称', trigger: 'blur' }],
  drawingNo: [{ required: true, message: '请输入图号', trigger: 'blur' }],
  material: [{ required: true, message: '请输入材质', trigger: 'blur' }],
  categoryCode: [{ required: true, message: '请选择分类', trigger: 'change' }]
}

const kpiCards = computed(() => {
  const total = rows.value.length
  const published = rows.value.filter((r) => r.status === '已发布').length
  const pending = rows.value.filter((r) => r.status === '待审核').length
  const frozen = rows.value.filter((r) => r.status === '已冻结').length
  return [
    { label: '筛选结果', value: pagination.total, unit: '项', tone: 'blue' },
    { label: '本页已发布', value: published, unit: '项', tone: 'green' },
    { label: '本页待审核', value: pending, unit: '项', tone: 'amber' },
    { label: '本页已冻结', value: frozen, unit: '项', tone: 'red' }
  ]
})

function statusTag(s) {
  return { 已发布: 'success', 待审核: 'warning', 草稿: 'info', 已冻结: 'danger', 已作废: 'info' }[s] || 'info'
}

async function loadCategory() {
  try {
    const res = await orderApi.listPartCategory()
    const list = res.data || []
    categoryTree.value = list
    const flat = []
    const walk = (arr) => arr.forEach((n) => { flat.push(n); if (n.children) walk(n.children) })
    walk(list)
    categoryFlat.value = flat
  } catch (e) {
    categoryTree.value = []
  }
}

async function reload() {
  loading.value = true
  try {
    const res = await orderApi.pagePart({ page: pagination.page, size: pagination.size, ...query })
    pagination.total = res.data?.total || 0
    rows.value = (res.data && res.data.records) || res.data || []
  } catch (e) {
    rows.value = []
  } finally {
    loading.value = false
  }
}

function onCategoryClick(node) {
  pagination.page = 1
  query.categoryCode = node.categoryCode
  reload()
}

function onReset() {
  pagination.page = 1
  query.keyword = ''
  query.status = ''
  query.categoryCode = ''
  reload()
}

function search() { pagination.page = 1; reload() }

function changePage(page) { pagination.page = page; reload() }
function changeSize(size) { pagination.size = size; pagination.page = 1; reload() }

async function openDetail(row) {
  bomEditing.value = false
  current.value = row
  drawer.value = true
  bomRows.value = []
  auditRows.value = []
  try {
    const [bomRes, auditRes, revisionRes] = await Promise.all([
      orderApi.listBom(row.partNo),
      orderApi.listAuditRecord(row.partNo),
      orderApi.listRevision(row.partNo)
    ])
    bomRows.value = bomRes.data || []
    auditRows.value = auditRes.data || []
    revisionRows.value = revisionRes.data || []
  } catch (e) {
    /* 允许为空 */
  }
}

function openCreate() {
  editing.value = false
  Object.assign(form, {
    partNo: '', partName: '', drawingNo: '', material: '', categoryCode: '',
    versionNo: 'A.1', blankSpec: '', quotaKg: 0, netWeightKg: 0, lossRate: 0.05,
    aircraftType: '', routeCode: '', revise: false
  })
  createDialog.value = true
}

async function onSubmit() {
  if (!formRef.value) return
  await formRef.value.validate(async (valid) => {
    if (!valid) return
    saving.value = true
    try {
      if (editing.value) await orderApi.updatePart({ ...form })
      else await orderApi.createPart({ ...form })
      ElMessage.success('零件已保存，请维护 BOM 后提交审核')
      createDialog.value = false
      reload()
    } catch (e) {
      /* 拦截器已提示 */
    } finally {
      saving.value = false
    }
  })
}

function openEdit(row) {
  editing.value = true
  Object.assign(form, row, { revise: row.status === '已发布' })
  createDialog.value = true
}

async function submitAudit(row) {
  try {
  await orderApi.submitPartAudit(row.partNo)
  ElMessage.success('已提交审核')
  reload()

  } catch (e) { /* 请求拦截器已展示错误 */ }
}

async function saveBom() {
  try {
  saving.value = true
  try {
    await orderApi.saveBom(current.value.partNo, { lines: bomRows.value })
    ElMessage.success('BOM 已保存')
    bomEditing.value = false
  } finally { saving.value = false }

  } catch (e) { /* 请求拦截器已展示错误 */ }
}

async function rejectPart(row) {
  try {
    const { value } = await ElMessageBox.prompt('请输入退回原因', '退回补正', { inputPattern: /\S+/, inputErrorMessage: '原因不能为空' })
    await orderApi.rejectPart(row.partNo, { reason: value })
    reload()
  } catch (e) { /* 已提示 */ }
}

async function voidPart(row) {
  try {await ElMessageBox.confirm(`确认作废零件 ${row.partNo}？存在未关闭工单时会阻止作废。`,'作废零件',{type:'warning'});await orderApi.voidPart(row.partNo);ElMessage.success('零件已作废');await reload()}catch(e) {}
}
async function unfreeze(row) {
  try {
  await orderApi.unfreezePart(row.partNo)
  ElMessage.success('零件已解冻')
  reload()

  } catch (e) { /* 请求拦截器已展示错误 */ }
}

async function onPublish(row) {
  try {
    await ElMessageBox.confirm(`确认发布零件「${row.partName}」？发布后可用于创建工单。`, '发布确认', {
      confirmButtonText: '发布',
      cancelButtonText: '取消',
      type: 'warning'
    })
    await orderApi.publishPart(row.partNo, {})
    ElMessage.success('已发布')
    reload()
  } catch (e) {
    /* 取消或失败 */
  }
}

async function onFreeze(row) {
  try {
    const { value } = await ElMessageBox.prompt('请输入冻结原因', '冻结零件', {
      confirmButtonText: '冻结',
      cancelButtonText: '取消',
      inputPlaceholder: '如：设计改版，等待图纸 B.1 发布'
    })
    await orderApi.freezePart(row.partNo, { frozenReason: value })
    ElMessage.success('已冻结')
    reload()
  } catch (e) {
    /* 取消或失败 */
  }
}

onMounted(() => {
  loadCategory()
  reload()
})
</script>

<style scoped>
.two-col {
  display: grid;
  grid-template-columns: 240px minmax(0, 1fr);
  gap: 14px;
  align-items: start;
}
.tree-panel .panel-body {
  padding: 6px 4px;
}
.tree-panel { background: #fff; border: 1px solid var(--line); border-radius: 8px; overflow: hidden; }
.tree-panel .panel-head { padding: 9px 14px; border-bottom: 1px solid var(--line); font-weight: 700; }
.right-col { min-width: 0; }
.tree-node {
  display: flex;
  justify-content: space-between;
  width: 100%;
  padding-right: 8px;
  font-size: 12.5px;
}
.tree-count {
  color: var(--ink-3);
  font-size: 11px;
}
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
.drawer-title {
  font-size: 13px;
  font-weight: 700;
  margin: 18px 0 8px;
  color: var(--ink);
  padding-left: 8px;
  border-left: 3px solid var(--blue);
}
.unit-hint {
  margin-left: 8px;
  color: var(--ink-3);
  font-size: 12px;
}
.bom-actions { display: flex; gap: 8px; margin-bottom: 10px; }
.bom-edit-row { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; margin: 12px 0; padding: 10px; background: var(--canvas, #f4f7fb); }
</style>
