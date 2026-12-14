import http from '@/utils/request'

/** 物料需求服务 —— 网关前缀 /api/material */
export const materialApi = {
  // UC03 领料与库存
  pageIssue: (params) => http.get('/material/issue/page', { params }),
  getIssue: (issueNo) => http.get(`/material/issue/${issueNo}`),
  createIssue: (data) => http.post('/material/issue', data),
  submitIssue: (issueNo) => http.post(`/material/issue/${issueNo}/submit`),
  closeIssue: (issueNo) => http.post(`/material/issue/${issueNo}/close`),
  changeIssueQuantity: (issueNo, data) => http.put(`/material/issue/${issueNo}/quantity`, data),
  listShortage: (woNo) => http.get(`/material/shortage/${woNo}`),
  approveIssue: (issueNo) => http.post(`/material/issue/${issueNo}/approve`),
  rejectIssue: (issueNo, data) => http.post(`/material/issue/${issueNo}/reject`, data),
  deliverIssue: (issueNo, data) => http.post(`/material/issue/${issueNo}/deliver`, data),
  listIssueLine: (issueNo) => http.get(`/material/issue/${issueNo}/line`),

  // 库存台账
  pageInventory: (params) => http.get('/material/inventory/page', { params }),
  getInventory: (materialCode, warehouseCode) =>
    http.get(`/material/inventory/${materialCode}/${warehouseCode}`),
  listBelowSafety: () => http.get('/material/inventory/below-safety'),
  listStockTransaction: (materialCode) =>
    http.get(`/material/inventory/${materialCode}/transaction`),

  // 物料需求
  listDemand: (woNo) => http.get(`/material/demand/${woNo}`),
  listFeedingList: (woNo) => http.get(`/material/feeding/${woNo}`),
  listReplenishAlert: (params) => http.get('/material/replenish/page', { params }),

  // 下拉
  listMaterialOptions: () => http.get('/material/options'),
  listWarehouseOptions: () => http.get('/material/warehouse/options')
}
