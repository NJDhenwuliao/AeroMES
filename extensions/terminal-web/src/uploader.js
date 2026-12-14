// Transport/storage injected. Only the Java ledger dispatches production reports.
export async function uploadCommand(command, { api, persist }) {
  const c = structuredClone(command)
  if (c.status !== 'pending') return c
  c.priorSubmission ??= Boolean(c.dispatched && !c.serverRegistered)
  c.status = 'sending'; c.attempts++; c.message = '正在核对服务端记录'; c.needsLogin = false
  await persist(c)
  try {
    const base = '/ext/terminal/commands/' + c.id
    const { requestKey, ...payload } = c.payload
    let remote = await api(base, 'PUT', { deviceId: c.deviceId, capturedAt: c.capturedAt,
      observedRevision: c.observedRevision, priorSubmission: c.priorSubmission, payload })
    c.serverRegistered = true
    await persist(c)
    // Accepted commands check linkage; ambiguous commands NEVER dispatch again.
    if (!['ABANDONED', 'SENDING'].includes(remote.status)) {
      remote = await api(base + (remote.uncertain || remote.status === 'ACCEPTED' ? '/reconcile' : '/dispatch'), 'POST')
    }
    c.remote = remote; c.dispatched = remote.dispatched; c.definitelyRejected = false
    c.status = remote.status === 'ACCEPTED' ? 'accepted' : remote.status === 'ABANDONED' ? 'discarded'
      : remote.status === 'SENDING' ? 'pending' : 'conflict'
    c.receipt = remote.receipt; c.message = remote.message
  } catch (error) {
    if (error.code === 'AUTH') { c.status = 'pending'; c.needsLogin = true }
    else c.status = error.uncertain || error.code === 'IN_FLIGHT' || error.code === 'BUSY' ? 'pending' : 'conflict'
    c.message = error.message || '提交未确认，请核对原命令'
    c.definitelyRejected = false
  }
  await persist(c)
  return c
}
