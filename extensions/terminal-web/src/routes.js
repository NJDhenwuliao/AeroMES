import { createRouter, createWebHistory } from 'vue-router'
import { Box, Collection, Connection, Monitor, Warning, WarningFilled, Operation } from '@element-plus/icons-vue'
import Terminal from './App.vue'
import ExceptionCenter from './ExceptionCenter.vue'
import SupplyCenter from './SupplyCenter.vue'
import AgentTaskCenter from './AgentTaskCenter.vue'
import KnowledgeCenter from './KnowledgeCenter.vue'
import RiskCenter from './RiskCenter.vue'
import PortfolioCenter from './PortfolioCenter.vue'
import FactoryAgent from './FactoryAgent.vue'

export const modules = [
  { name: 'factory', path: '/factory-agent', label: '工厂运营 Agent', enter: '进入工厂 Agent', icon: Operation, component: FactoryAgent },
  { name: 'portfolio', path: '/supply-portfolio', label: '供料风险分诊', enter: '进入分诊', icon: Operation, component: PortfolioCenter },
  { name: 'supply', path: '/supply', label: '批次供料', enter: '进入供料中心', icon: Box, component: SupplyCenter },
  { name: 'risks', path: '/supply-risks', label: '冻结待办', enter: '进入风险待办', icon: WarningFilled, component: RiskCenter },
  { name: 'agent', path: '/agent-tasks', label: '保障 Agent', enter: '进入任务中心', icon: Connection, component: AgentTaskCenter },
  { name: 'exceptions', path: '/exceptions', label: '异常中心', enter: '进入异常中心', icon: Warning, component: ExceptionCenter },
  { name: 'terminal', path: '/', label: '生产终端', enter: '进入工作台', icon: Monitor, component: Terminal },
  { name: 'knowledge', path: '/knowledge', label: '知识库', enter: '进入知识库', icon: Collection, component: KnowledgeCenter },
]

export const router = createRouter({
  history: createWebHistory(),
  routes: modules.map(({ name,path,component,label,enter }) => ({ name,path,component,meta:{label,enter} })),
  scrollBehavior(to, from, saved) {
    if (saved) return saved
    if (to.hash) {
      const target = document.getElementById(to.hash.slice(1))
      if (target) return { el: target }
      if (to.fullPath.split('#')[0] === from.fullPath.split('#')[0]) return false
    }
    return { top: 0 }
  },
})
