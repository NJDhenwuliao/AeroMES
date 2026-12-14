import { defineStore } from 'pinia'
import { getStoredUser, setStoredUser, setToken, clearToken } from '@/utils/auth'
import http from '@/utils/request'

export const useUserStore = defineStore('user', {
  state: () => ({
    user: getStoredUser(),
    roles: [
      { key: 'ADMIN', label: '系统管理员' },
      { key: 'SUPERVISOR', label: '生产主管' },
      { key: 'PLANNER', label: '计划员' },
      { key: 'WAREHOUSE', label: '仓库管理员' },
      { key: 'TEAM_LEADER', label: '班组长' },
      { key: 'OPERATOR', label: '操作工人' },
      { key: 'QC', label: '质量检验员' }
    ]
  }),
  getters: {
    empName: (s) => (s.user && s.user.empName) || '',
    empNo: (s) => (s.user && s.user.empNo) || '',
    roleList: (s) => (s.user && s.user.roles) || [],
    workshop: (s) => (s.user && s.user.workshop) || '',
    isAdmin: (s) => ((s.user && s.user.roles) || []).indexOf('ADMIN') >= 0
  },
  actions: {
    hasRole(code) {
      return this.roleList.indexOf(code) >= 0 || this.isAdmin
    },
    async login(payload) {
      const res = await http.post('/auth/login', payload)
      const data = res.data || {}
      setToken(data.token)
      const user = {
        userId: data.userId,
        username: data.username,
        empNo: data.empNo,
        empName: data.empName,
        roles: data.roles || [],
        workshop: data.workshop
      }
      setStoredUser(user)
      this.user = user
      return user
    },
    logout() {
      clearToken()
      this.user = null
    }
  }
})
