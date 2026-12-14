<template>
  <div>
    <div class="notice blue">本阶段开放工单工序查询。报工、检验和流转操作将在下一阶段开放。</div>
    <div class="card"><div class="card-bd toolbar">
      <el-input v-model="woNo" placeholder="输入工单号，留空查询前 200 道工序" clearable style="width:360px" @keyup.enter="reload" />
      <el-button type="primary" @click="reload">查询工序</el-button>
    </div></div>
    <DataPanel title="工单工序" :data="rows" :count="rows.length" :loading="loading">
      <el-table-column prop="woNo" label="工单号" min-width="190" />
      <el-table-column prop="opSeq" label="工序号" width="80" />
      <el-table-column prop="opName" label="工序名称" min-width="140" />
      <el-table-column prop="workCenter" label="工作中心" min-width="150" />
      <el-table-column prop="planHours" label="标准工时" width="100" />
      <el-table-column prop="planQty" label="计划数量" width="90" />
      <el-table-column prop="doneQty" label="完工数量" width="90" />
      <el-table-column prop="status" label="状态" width="100" />
    </DataPanel>
  </div>
</template>
<script setup>
import { ref, onMounted, onActivated } from 'vue'
import DataPanel from '@/components/DataPanel.vue'
import { processApi } from '@/api/process'
const woNo = ref(''), rows = ref([]), loading = ref(false)
async function reload() {
  loading.value = true
  try { rows.value = (await processApi.listActiveOperationOptions(woNo.value ? { woNo: woNo.value } : {})).data || [] }
  finally { loading.value = false }
}
onMounted(reload)
</script>
