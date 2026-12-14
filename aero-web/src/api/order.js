import http from '@/utils/request'

/** 工单管理服务 —— 网关前缀 /api/order */
export const orderApi = {
  // UC01 零件主数据
  pagePart: (params) => http.get('/order/part/page', { params }),
  getPart: (partNo) => http.get(`/order/part/${partNo}`),
  createPart: (data) => http.post('/order/part', data),
  updatePart: (data) => http.put('/order/part', data),
  submitPartAudit: (partNo, data) => http.post(`/order/part/${partNo}/submit`, data),
  publishPart: (partNo, data) => http.post(`/order/part/${partNo}/publish`, data),
  rejectPart: (partNo, data) => http.post(`/order/part/${partNo}/reject`, data),
  unfreezePart: (partNo) => http.post(`/order/part/${partNo}/unfreeze`),
  voidPart: partNo=>http.post(`/order/part/${partNo}/void`),
  freezePart: (partNo, data) => http.post(`/order/part/${partNo}/freeze`, data),
  listPartCategory: () => http.get('/order/part/category/tree'),
  listAuditRecord: (partNo) => http.get(`/order/part/${partNo}/audit`),
  listBom: (partNo) => http.get(`/order/part/${partNo}/bom`),
  listRevision: (partNo) => http.get(`/order/part/${partNo}/revision`),
  saveBom: (partNo, data) => http.put(`/order/part/${partNo}/bom`, data),

  lifecycleWorkOrder: (no, action, data={}) => http.post(`/order/work-order/${no}/${action}`,data),
  // UC02 工单创建与物料展开
  pageWorkOrder: (params) => http.get('/order/work-order/page', { params }),
  getWorkOrder: (woNo) => http.get(`/order/work-order/${woNo}`),
  createWorkOrder: (data) => http.post('/order/work-order', data),
  splitWorkOrder: (data) => http.post('/order/work-order/from-sales-order', data),
  releaseWorkOrder: (woNo) => http.post(`/order/work-order/${woNo}/release`),
  submitWorkOrder: (woNo) => http.post(`/order/work-order/${woNo}/submit`),
  returnWorkOrder: (woNo) => http.post(`/order/work-order/${woNo}/return`),
  getKitRate: (woNo) => http.get(`/order/work-order/${woNo}/kit-rate`),
  getWoSnapshot: (woNo) => http.get(`/order/work-order/${woNo}/snapshot`),
  listSalesOrders: () => http.get('/order/work-order/sales-order/options'),
  terminateWorkOrder: (woNo, data) => http.post(`/order/work-order/${woNo}/terminate`, data),
  expandDemand: (woNo) => http.post(`/order/work-order/${woNo}/expand-demand`),
  previewDemand: (partNo, qty) => http.get('/order/work-order/demand-preview', { params: { partNo, qty } }),
  listWoOperation: (woNo) => http.get(`/order/work-order/${woNo}/operation`),

  // UC04 工艺路线
  pageRoute: (params) => http.get('/order/route/page', { params }),
  getRoute: (routeCode) => http.get(`/order/route/${routeCode}`),
  reviseRoute: (code,data)=>http.post(`/order/route/${code}/revise`,data),
  listRouteRevision: code=>http.get(`/order/route/${code}/revision`),
  createRoute: (data) => http.post('/order/route', data),
  updateRoute: (data) => http.put('/order/route', data),
  approveRoute: (routeCode, data) => http.post(`/order/route/${routeCode}/approve`, data),
  submitRoute: (routeCode) => http.post(`/order/route/${routeCode}/submit`),
  addRouteOperation: (routeCode, data) => http.post(`/order/route/${routeCode}/operation`, data),
  updateRouteOperation: (code, seq, data) => http.put(`/order/route/${code}/operation/${seq}`, data),
  rejectRoute: (code) => http.post(`/order/route/${code}/reject`),
  reopenRoute: (code) => http.post(`/order/route/${code}/reopen`),
  listEquipmentResources: () => http.get('/order/route/equipment/options'),
  disableRoute: (routeCode, data) => http.post(`/order/route/${routeCode}/disable`, data),
  listRouteOperation: (routeCode) => http.get(`/order/route/${routeCode}/operation`),

  // 通用下拉
  listPartOptions: () => http.get('/order/part/options'),
  listWorkshopOptions: () => http.get('/order/workshop/options')
}
