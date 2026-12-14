import http from '@/utils/request'

/** 进度看板服务 —— 网关前缀 /api/board */
export const boardApi = {
  previewReport: data=>http.post('/board/report/preview',data),
  archiveReport: no=>http.post(`/board/report/instance/${no}/archive`),
  auditQuality: (no,data)=>http.post(`/board/quality/${no}/audit`,data),
  qualityOriginal: no=>http.get(`/board/quality/${no}/original`),
  cancelExpedite: (no,data)=>http.post(`/board/expedite/${no}/cancel`,data),
  // UC08 看板
  listBoardView: () => http.get('/board/view'),
  getBoardData: (viewCode, params) => http.get(`/board/view/${viewCode}/data`, { params }),
  listBoardItem: (viewCode, params) => http.get(`/board/view/${viewCode}/item`, { params }),
  refreshBoard: (viewCode) => http.post(`/board/view/${viewCode}/refresh`),
  getOverviewKpi: (params) => http.get('/board/overview', { params }),

  // UC09 延期预警
  pageDelayAlert: (params) => http.get('/board/alert/page', { params }),
  getDelayAlert: (alertNo) => http.get(`/board/alert/${alertNo}`),
  scanDelayAlert: (data) => http.post('/board/alert/scan', data),
  closeDelayAlert: (alertNo, data) => http.post(`/board/alert/${alertNo}/close`, data),
  registerAlertReason: (no,data)=>http.post(`/board/alert/${no}/reason`,data),
  notifications: ()=>http.get('/board/notifications'),
  readNotification: id=>http.post(`/board/notifications/${id}/read`),

  pageExpediteMeasure: (params) => http.get('/board/expedite/page', { params }),
  createExpediteMeasure: (data) => http.post('/board/expedite', data),
  approveExpediteMeasure: (measureNo, data) =>
    http.post(`/board/expedite/${measureNo}/approve`, data),

  // UC10 质量与准时率
  pageQualityStat: (params) => http.get('/board/quality/page', { params }),
  calcQualityStat: (data) => http.post('/board/quality/calc', data),
  listDefectSummary: (statNo) => http.get(`/board/quality/${statNo}/defect`),
  getOtdStat: (params) => http.get('/board/quality/otd', { params }),

  // UC11 报表
  pageReportTemplate: (params) => http.get('/board/report/template', { params }),
  pageReportInstance: (params) => http.get('/board/report/instance/page', { params }),
  generateReport: (data) => http.post('/board/report/generate', data),
  retryReport: (instanceNo) => http.post(`/board/report/instance/${instanceNo}/retry`),
  downloadReport: (instanceNo) =>
    http.get(`/board/report/instance/${instanceNo}/download`, { responseType: 'blob' })
}
