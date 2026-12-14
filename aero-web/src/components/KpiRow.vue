<template>
  <div class="kpi-row">
    <div v-for="(c, i) in cards" :key="i" class="kpi-card" :class="'tone-' + (c.tone || 'blue')">
      <div class="kpi-label">{{ c.label }}</div>
      <div class="kpi-value">
        {{ c.value }}<span v-if="c.unit" class="kpi-unit">{{ c.unit }}</span>
      </div>
      <div v-if="c.sub" class="kpi-sub">{{ c.sub }}</div>
    </div>
  </div>
</template>

<script setup>
defineProps({
  cards: { type: Array, default: () => [] }
})
</script>

<style scoped>
.kpi-row {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(160px, 1fr));
  gap: 12px;
  margin-bottom: 14px;
}
.kpi-card {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 12px 14px;
  border-left: 3px solid var(--blue);
}
.kpi-label {
  font-size: 11.5px;
  color: var(--ink-3);
  letter-spacing: 0.4px;
}
.kpi-value {
  font-size: 22px;
  font-weight: 700;
  color: var(--ink);
  line-height: 1.35;
  margin-top: 2px;
}
.kpi-unit {
  font-size: 12px;
  font-weight: 400;
  color: var(--ink-3);
  margin-left: 3px;
}
.kpi-sub {
  font-size: 11.5px;
  color: var(--ink-3);
}
.kpi-card.tone-green { border-left-color: var(--green); }
.kpi-card.tone-green .kpi-value { color: var(--green); }
.kpi-card.tone-amber { border-left-color: var(--amber); }
.kpi-card.tone-amber .kpi-value { color: var(--amber); }
.kpi-card.tone-red { border-left-color: var(--red); }
.kpi-card.tone-red .kpi-value { color: var(--red); }
.kpi-card.tone-purple { border-left-color: var(--purple); }
.kpi-card.tone-purple .kpi-value { color: var(--purple); }
</style>
