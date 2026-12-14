import http from '@/utils/request'

/** 人员工时服务 —— 网关前缀 /api/labor */
export const laborApi = {
  saveWorker: data=>http.post('/labor/worker',data),
  settleLabor: no=>http.post(`/labor/record/${no}/settle`),
  voidLabor: (no,data)=>http.post(`/labor/record/${no}/void`,data),
  resubmitLabor: (no,data)=>http.post(`/labor/record/${no}/resubmit`,data),
  clockIn: data => http.post('/labor/punch/in',data),
  clockOut: no => http.post(`/labor/punch/out/${no}`),
  // UC07 派工与工时
  pageWorker: (params) => http.get('/labor/worker/page', { params }),
  listWorkerLoad: (params) => http.get('/labor/worker/load', { params }),
  listAvailableWorker: (params) => http.get('/labor/worker/available', { params }),

  pageAssignment: (params) => http.get('/labor/assignment/page', { params }),
  createAssignment: (data) => http.post('/labor/assignment', data),
  cancelAssignment: (id) => http.post(`/labor/assignment/${id}/cancel`),

  pageLaborRecord: (params) => http.get('/labor/record/page', { params }),
  createLaborRecord: (data) => http.post('/labor/record', data),
  auditLaborRecord: (laborNo, data) =>
    http.post(`/labor/record/${laborNo}/audit`, data),
  batchAuditLabor: (data) => http.post('/labor/record/batch-audit', data),

  listPunchRecord: (params) => http.get('/labor/punch', { params }),
  punch: (data) => http.post('/labor/punch', data),

  // 成本归集
  listCostCollection: (params) => http.get('/labor/cost', { params })
}
