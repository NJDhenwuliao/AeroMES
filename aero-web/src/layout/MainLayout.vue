<template>
  <div class="app-shell">
    <!-- 顶部栏 -->
    <header class="topbar">
      <div class="brand">
        <div class="logo">AE</div>
        <div class="brand-text">
          <div class="brand-title">航空零部件制造执行与进度管理系统</div>
          <div class="brand-sub">AeroMES</div>
        </div>
      </div>
      <div class="topbar-right">
        <el-badge :value="unreadCount" :hidden="unreadCount===0" :max="99"><el-button size="small" @click="openNotifications">站内消息</el-button></el-badge>
        <label class="role-sel">
          <span>当前角色</span>
          <select v-model="currentRole" @change="onRoleChange($event.target.value)">
            <option v-for="r in roleOptions" :key="r.value" :value="r.value">{{ r.label }}</option>
          </select>
        </label>
        <div class="env-tag">车间：{{ workshopLabel }}</div>
        <div class="date-tag">{{ today }}</div>
        <a class="logout" @click="onLogout">退出</a>
      </div>
    </header>

    <div class="layout">
      <!-- 左侧导航：按服务划分 -->
      <aside class="sidebar">
        <div v-for="pkg in packages" :key="pkg.name" class="nav-group">
          <div class="nav-group-title">{{ pkg.name }}</div>
          <a
            v-for="m in pkg.items"
            :key="m.name"
            class="nav-item"
            :class="{ active: route.name === m.name }"
            @click="go(m)"
          >
            <span class="nav-code">{{ m.uc }}</span>
            <span class="nav-label">{{ m.title }}</span>
          </a>
        </div>
        <div class="nav-foot">五个业务微服务<br>航空制造执行与进度管理</div>
      </aside>

      <!-- 主内容区 -->
      <main class="content">
        <div class="page-head">
          <div>
            <span class="uc-badge">{{ route.meta.uc }}</span>
            <h2 class="page-title">{{ route.meta.title }}</h2>
            <div class="page-sub">{{ currentSub }}</div>
          </div>
          <div class="actor-chip">
            <span class="dot"></span>参与者：{{ currentActor }}
          </div>
        </div>

        <router-view v-slot="{ Component }">
          <component :is="Component" />
        </router-view>
      </main>
    </div>
    <el-drawer v-model="notificationDrawer" title="站内消息" size="560px">
      <el-button size="small" @click="loadNotifications">刷新</el-button>
      <el-empty v-if="!notifications.length" description="暂无站内消息" />
      <div v-for="notice in notifications" :key="notice.id" class="notification-card">
        <p>{{notice.message}}</p><small>{{notice.createdAt}} · {{notice.workshop||'全厂'}}</small>
        <el-button v-if="!notice.readAt" link type="primary" @click="readNotice(notice)">标记已读</el-button>
        <el-tag v-else size="small" type="info">已读</el-tag>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, ref, onMounted, onBeforeUnmount } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { useUserStore } from '@/store/user'
import { boardApi } from '@/api/board'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const notifications=ref([]),notificationDrawer=ref(false)
const unreadCount=computed(()=>notifications.value.filter(n=>!n.readAt).length)
async function loadNotifications(){try {const res=await boardApi.notifications();notifications.value=res.data||[]}catch(e) {}}
async function openNotifications(){notificationDrawer.value=true;await loadNotifications()}
async function readNotice(notice){try {await boardApi.readNotification(notice.id);await loadNotifications()}catch(e) {}}
let notificationTimer
onMounted(()=>{loadNotifications();notificationTimer=setInterval(loadNotifications,30000)})
onBeforeUnmount(()=>clearInterval(notificationTimer))


const today = ref(formatDate(new Date()))

const packages = [
  {
    name: '工单管理',
    items: [
      { name: 'PartMaster', uc: 'UC01', title: '零件主数据管理' },
      { name: 'WorkOrderCreate', uc: 'UC02', title: '工单创建与物料展开' }
    ]
  },
  {
    name: '物料需求',
    items: [{ name: 'MaterialIssue', uc: 'UC03', title: '领料申请与库存扣减' }]
  },
  {
    name: '工序流转',
    items: [
      { name: 'RouteDefine', uc: 'UC04', title: '工序路线定义' },
      { name: 'OperationFlow', uc: 'UC05', title: '工单流转与报工' },
      { name: 'EquipmentOccupancy', uc: 'UC06', title: '设备/工装占用登记' }
    ]
  },
  {
    name: '人员工时',
    items: [{ name: 'DispatchLabor', uc: 'UC07', title: '派工与工时登记' }]
  },
  {
    name: '进度看板',
    items: [
      { name: 'ProgressBoard', uc: 'UC08', title: '生产进度看板' },
      { name: 'DelayAlert', uc: 'UC09', title: '延期预警与赶工' },
      { name: 'QualityStats', uc: 'UC10', title: '合格率与准时率统计' },
      { name: 'ReportExport', uc: 'UC11', title: '日报月报导出' }
    ]
  }
]

const metaMap = {
  PartMaster: { sub: '维护零件分类、图号、材料牌号与材料定额，是创建生产工单的前置基础数据', actor: '计划员 / 工艺主管' },
  WorkOrderCreate: { sub: '依据生产订单创建工单，并按材料定额/BOM 自动展开物料需求清单', actor: '生产计划员' },
  MaterialIssue: { sub: '发起领料申请 → 仓库发料 → 系统自动扣减库存台账并触发补料预警', actor: '操作工人 / 仓库管理员' },
  RouteDefine: { sub: '定义「下料→加工→热处理→检验」标准工序序列、工时定额与关键工序标记', actor: '工艺主管 / 计划员' },
  OperationFlow: { sub: '按工序开工、报工、检验和转下道，追溯加工数量与处置记录。', actor: '操作工人 / 班组长 / 检验员' },
  EquipmentOccupancy: { sub: '登记设备与工装的占用时段、关联工单与操作者，并处理占用冲突', actor: '班组长 / 设备管理员' },
  DispatchLabor: { sub: '按技能与资格派工至工序，并登记准备工时、加工工时与产出数量', actor: '班组长 / 操作工人' },
  ProgressBoard: { sub: '按工单 / 车间 / 月份三个维度可视化生产进度与达成情况', actor: '生产主管 / 车间主任' },
  DelayAlert: { sub: '滚动推算预计完工日，分级触发预警并登记赶工方案', actor: '生产主管 / 计划员' },
  QualityStats: { sub: '统计各车间一次合格率、缺陷分布与月度准时交付率（OTD）', actor: '质量主管 / 生产主管' },
  ReportExport: { sub: '按模板汇总各域数据生成日报、周报、月报，支持多格式生成、下载与归档', actor: '计划调度组 / 生产管理部' }
}

const currentSub = computed(() => (metaMap[route.name] || {}).sub || '')
const currentActor = computed(() => (metaMap[route.name] || {}).actor || '')

const roleOptions = computed(() =>
  userStore.roles.filter((r) => userStore.roleList.includes(r.key)).map((r) => ({ value: r.key, label: r.label }))
)

const currentRole = ref((userStore.roleList[0] || 'SUPERVISOR').toString().split(',')[0])
const workshopLabel = computed(() => userStore.workshop || 'W03 机加车间')

function onRoleChange(val) {
  currentRole.value = val
}

function go(item) {
  router.push({ name: item.name })
}

async function onLogout() {
  try {
    await ElMessageBox.confirm('确认退出登录？', '提示', {
      confirmButtonText: '退出',
      cancelButtonText: '取消',
      type: 'warning'
    })
    userStore.logout()
    router.replace('/login')
  } catch (e) {
    /* 取消 */
  }
}

function formatDate(d) {
  const p = (n) => String(n).padStart(2, '0')
  return d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate())
}
</script>

<style scoped>
.stage-tag { margin-left: 5px; color: var(--ink-3); font-size: 10px; font-weight: normal; }
.notification-card { margin-top: 12px; padding: 12px; border: 1px solid var(--line); border-radius: 6px; }
.notification-card small { color: var(--ink-3); margin-right: 12px; }
.topbar-right .logout {
  cursor: pointer;
  padding: 4px 10px;
  border-radius: 5px;
  background: rgba(255, 255, 255, 0.13);
  border: 1px solid rgba(255, 255, 255, 0.22);
}
.topbar-right .logout:hover {
  background: rgba(255, 255, 255, 0.24);
}
</style>
