<template>
  <div class="panel">
    <div class="panel-head">
      <div class="panel-title">
        {{ title }}
        <span v-if="count !== null" class="panel-count">{{ count }} 条</span>
      </div>
      <div class="panel-extra">
        <slot name="extra"></slot>
      </div>
    </div>
    <div class="panel-body">
      <el-table
        :data="data"
        :height="height"
        size="small"
        border
        stripe
        v-loading="loading"
        element-loading-text="加载中…"
        :row-class-name="rowClassName || rowClass"
        @row-click="$emit('row-click', $event)"
        style="width: 100%"
      >
        <slot></slot>
        <template #empty>
          <div class="empty-tip">{{ emptyText }}</div>
        </template>
      </el-table>
    </div>
    <div v-if="showPager" class="panel-foot">
      <el-pagination
        background
        small
        layout="total, prev, pager, next, sizes"
        :total="total"
        :current-page="page"
        :page-size="size"
        :page-sizes="[10, 20, 50, 100]"
        @current-change="$emit('page-change', $event)"
        @size-change="$emit('size-change', $event)"
      />
    </div>
  </div>
</template>

<script setup>
defineProps({
  title: { type: String, default: '数据列表' },
  count: { type: Number, default: null },
  data: { type: Array, default: () => [] },
  loading: { type: Boolean, default: false },
  height: { type: [String, Number], default: undefined },
  emptyText: { type: String, default: '暂无数据' },
  showPager: { type: Boolean, default: false },
  total: { type: Number, default: 0 },
  page: { type: Number, default: 1 },
  size: { type: Number, default: 20 },
  rowClass: { type: [Function, String], default: undefined },
  rowClassName: { type: [Function, String], default: undefined }
})
defineEmits(['page-change', 'size-change', 'row-click'])
</script>

<style scoped>
.panel {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 8px;
  margin-bottom: 14px;
  overflow: hidden;
}
.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 9px 14px;
  border-bottom: 1px solid var(--line);
  background: #fbfcfd;
}
.panel-title {
  font-size: 13px;
  font-weight: 700;
  color: var(--ink);
  display: flex;
  align-items: center;
  gap: 8px;
}
.panel-count {
  font-size: 11px;
  font-weight: 400;
  color: var(--ink-3);
}
.panel-extra {
  display: flex;
  align-items: center;
  gap: 8px;
}
.panel-body {
  padding: 10px 12px;
}
.panel-foot {
  padding: 8px 12px;
  border-top: 1px solid var(--line);
  display: flex;
  justify-content: flex-end;
  background: #fbfcfd;
}
.empty-tip {
  color: var(--ink-3);
  font-size: 12px;
  padding: 18px 0;
}
</style>
