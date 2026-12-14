export function parseWorkCode(input) {
  const text = input.trim()
  let woNo = text, opSeq = null
  if (text.startsWith('aeromes://')) {
    const url = new URL(text)
    if (url.hostname !== 'work-order') throw new Error('只识别工单二维码')
    woNo = decodeURIComponent(url.pathname.slice(1))
    if (url.searchParams.has('opSeq')) opSeq = Number(url.searchParams.get('opSeq'))
  }
  if (!/^[A-Za-z0-9_-]{1,60}$/.test(woNo) || (opSeq !== null && (!Number.isInteger(opSeq) || opSeq <= 0))) throw new Error('工单码格式不正确')
  return { woNo, opSeq }
}

export function validateReport(form, operation) {
  const reportQty = Number(form.reportQty), ngQty = Number(form.ngQty)
  const prepHours = Number(form.prepHours), runHours = Number(form.runHours)
  if (!Number.isSafeInteger(reportQty) || reportQty <= 0 || !Number.isSafeInteger(ngQty) || ngQty < 0 || ngQty > reportQty) throw new Error('请检查报工数量和不良数')
  if (![prepHours, runHours].every(n => Number.isFinite(n) && n >= 0 && Math.abs(n * 100 - Math.round(n * 100)) < 1e-7) || prepHours + runHours > 12) throw new Error('工时须为非负数、最多两位小数，合计不超过12小时')
  if (operation.status !== '加工中') throw new Error('缓存工序不是加工中，请联网开工并刷新')
  const remaining = Number(operation.reworkPending) > 0 ? Number(operation.reworkPending) : Number(operation.planQty) - Number(operation.doneQty || 0)
  if (reportQty > remaining) throw new Error('数量超过当前快照可报数量')
  if (ngQty > 0 && (!form.defectItem?.trim() || !['返工', '返修', '报废', '让步接收'].includes(form.disposition))) throw new Error('不良品须填写缺陷和处置方式')
  return { reportQty, ngQty, prepHours, runHours,
    disposition: ngQty ? form.disposition : null, defectItem: ngQty ? form.defectItem.trim() : null }
}

export function newCommand(user, deviceId, operation, form) {
  const id = crypto.randomUUID()
  return { id, ownerId: String(user.userId), empNo: user.empNo, deviceId,
    capturedAt: new Date().toISOString(), observedRevision: operation.revision,
    status: 'pending', dispatched: false, attempts: 0, message: '已保存到本机，尚未接收',
    payload: { woNo: operation.woNo, opSeq: operation.opSeq, empNo: user.empNo,
      ...validateReport(form, operation), requestKey: 'terminal:' + id } }
}

export function matchingReceipt(command, row) {
  const p = command.payload
  return row.requestKey === p.requestKey && row.empNo === p.empNo && row.woNo === p.woNo && row.opSeq === p.opSeq
    && row.reportQty === p.reportQty && row.ngQty === p.ngQty
    && Number(row.prepHours) === p.prepHours && Number(row.runHours) === p.runHours
    && (row.disposition || null) === p.disposition && (row.defectItem || null) === p.defectItem
}

export const statusLabels = { pending: '待上传', sending: '发送中', accepted: '已接收', conflict: '需复核', discarded: '已放弃' }
