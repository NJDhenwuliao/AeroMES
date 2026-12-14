import { createRouter, createWebHashHistory } from 'vue-router'
import { getToken } from '@/utils/auth'

/**
 * 路由与 11 个用例一一对应，component 名与 UML 用例同名。
 * meta.uc 用于左侧导航编码显示，meta.group 对应五个服务分组。
 */
const routes = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/LoginView.vue'),
    meta: { title: '登录', public: true }
  },
  {
    path: '/',
    component: () => import('@/layout/MainLayout.vue'),
    redirect: '/order/part',
    children: [
      {
        path: 'order/part',
        name: 'PartMaster',
        component: () => import('@/views/PartMaster.vue'),
        meta: { title: '零件主数据管理', uc: 'UC01', group: '工单管理' }
      },
      {
        path: 'order/work-order',
        name: 'WorkOrderCreate',
        component: () => import('@/views/WorkOrderCreate.vue'),
        meta: { title: '工单创建与物料展开', uc: 'UC02', group: '工单管理' }
      },
      {
        path: 'material/issue',
        name: 'MaterialIssue',
        component: () => import('@/views/MaterialIssue.vue'),
        meta: { title: '领料申请与库存扣减', uc: 'UC03', group: '物料需求' }
      },
      {
        path: 'process/route',
        name: 'RouteDefine',
        component: () => import('@/views/RouteDefine.vue'),
        meta: { title: '工序路线定义', uc: 'UC04', group: '工序流转' }
      },
      {
        path: 'process/flow',
        name: 'OperationFlow',
        component: () => import('@/views/OperationFlow.vue'),
        meta: { title: '工单流转与报工', uc: 'UC05', group: '工序流转' }
      },
      {
        path: 'process/occupancy',
        name: 'EquipmentOccupancy',
        component: () => import('@/views/EquipmentOccupancy.vue'),
        meta: { title: '设备/工装占用登记', uc: 'UC06', group: '工序流转' }
      },
      {
        path: 'labor/dispatch',
        name: 'DispatchLabor',
        component: () => import('@/views/DispatchLabor.vue'),
        meta: { title: '派工与工时登记', uc: 'UC07', group: '人员工时' }
      },
      {
        path: 'board/progress',
        name: 'ProgressBoard',
        component: () => import('@/views/ProgressBoard.vue'),
        meta: { title: '生产进度看板', uc: 'UC08', group: '进度看板' }
      },
      {
        path: 'board/alert',
        name: 'DelayAlert',
        component: () => import('@/views/DelayAlert.vue'),
        meta: { title: '延期预警与赶工', uc: 'UC09', group: '进度看板' }
      },
      {
        path: 'board/quality',
        name: 'QualityStats',
        component: () => import('@/views/QualityStats.vue'),
        meta: { title: '合格率与准时率统计', uc: 'UC10', group: '进度看板' }
      },
      {
        path: 'board/report',
        name: 'ReportExport',
        component: () => import('@/views/ReportExport.vue'),
        meta: { title: '日报月报导出', uc: 'UC11', group: '进度看板' }
      }
    ]
  },
  { path: '/:pathMatch(.*)*', redirect: '/order/part' }
]

const router = createRouter({
  history: createWebHashHistory(),
  routes
})

router.beforeEach((to, from, next) => {
  document.title = (to.meta.title ? to.meta.title + ' - ' : '') + '航空零部件制造执行与进度管理系统'
  if (to.meta.public) {
    next()
    return
  }
  if (!getToken()) {
    next({ path: '/login', query: { redirect: to.fullPath } })
    return
  }
  next()
})

export default router
