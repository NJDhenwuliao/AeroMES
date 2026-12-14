export class ApiError extends Error {
  constructor(message, code, uncertain = false) { super(message); this.code = code; this.uncertain = uncertain }
}
export async function call(path, token, method = 'GET', body) {
  let response
  try {
    response = await fetch(path.startsWith('/ext/') || path.startsWith('/supply-api/') ? path : '/api' + path, { method, headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: 'Bearer ' + token } : {}) },
      ...(body !== undefined ? { body: JSON.stringify(body) } : {}), signal: AbortSignal.timeout(path.startsWith('/ext/') ? 60000 : 15000), cache: 'no-store' })
  } catch { throw new ApiError('网络未确认结果，保留原命令重试', 'NETWORK', true) }
  let result
  try { result = await response.json() } catch { throw new ApiError('服务器响应无法确认，保留原命令', 'NETWORK', true) }
  if (result.code === 1002 || response.status === 401) throw new ApiError('登录已过期，请原账号重新登录后补传', 'AUTH')
  if (response.status >= 500 || Number(result.code) >= 5000) throw new ApiError(result.message || result.msg || '下游暂不可用', 'NETWORK', true)
  if (result.code !== 0) throw new ApiError(result.message || result.msg || '请求被拒绝', result.code || response.status)
  return result.data
}
