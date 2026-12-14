import http from '@/utils/request'

/** 工序流转服务 —— 网关前缀 /api/process */
export const processApi = {
  listOperation: (woNo) => http.get('/process/operation', { params: { woNo } }),
  // UC05 报工与工序流转
  pageReport: (params) => http.get('/process/report/page', { params }),
  createReport: (data) => http.post('/process/report', data),
  revokeReport: (reportNo, data) => http.post(`/process/report/${reportNo}/revoke`, data),
  startOperation: (data) => http.post('/process/operation/start', data),
  finishOperation: (data) => http.post('/process/operation/finish', data),
  holdOperation: (data) => http.post('/process/operation/hold', data),
  resumeOperation: (data) => http.post('/process/operation/resume', data),
  transferOperation: (data) => http.post('/process/operation/transfer', data),
  listOperationLog: (woNo, opSeq) =>
    http.get('/process/operation/log', { params: { woNo, opSeq } }),

  // 检验
  pageInspection: (params) => http.get('/process/inspection/page', { params }),
  createInspection: (data) => http.post('/process/inspection', data),
  approveScrap: (data) => http.post('/process/inspection/scrap-approval', data),

  // UC06 设备 / 工装占用
  pageOccupancy: (params) => http.get('/process/occupancy/page', { params }),
  createOccupancy: (data) => http.post('/process/occupancy', data),
  releaseOccupancy: (occupancyNo) =>
    http.post(`/process/occupancy/${occupancyNo}/release`),
  activateOccupancy: no=>http.post(`/process/occupancy/${no}/activate`),
  checkConflict: (params) => http.get('/process/occupancy/check-conflict', { params }),
  listOccupancyPlan: (occupancyNo) =>
    http.get(`/process/occupancy/${occupancyNo}/plan`),

  // 设备与工装台账
  pageEquipment: (params) => http.get('/process/equipment/page', { params }),
  pageTooling: (params) => http.get('/process/tooling/page', { params }),
  updateEquipmentState: (equipmentCode, data) =>
    http.post(`/process/equipment/${equipmentCode}/state`, data),

  // 排产计划
  listSchedule: (params) => http.get('/process/schedule', { params }),
  autoSchedule: (data) => http.post('/process/schedule/auto', data),

  // 下拉
  listActiveOperationOptions: (params) => http.get('/process/operation/active-options', { params }),
  listEquipmentOptions: () => http.get('/process/equipment/options'),
  listToolingOptions: () => http.get('/process/tooling/options')
}
