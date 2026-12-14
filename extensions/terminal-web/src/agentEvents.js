// Fetch supports Authorization headers. Tokens never appear in SSE URLs.
export async function consumeEvents(response, onEvent, signal) {
  if (!response.ok || !response.body) throw new Error('进度流暂不可用')
  const reader = response.body.getReader(), decoder = new TextDecoder()
  let buffer = ''
  try {
    while (!signal.aborted) {
      const { value, done } = await reader.read()
      if (done) break
      buffer = (buffer + decoder.decode(value, { stream: true })).replace(/\r\n/g, '\n')
      if (buffer.length > 262144) throw new Error('进度事件超出限制')
      let end
      while ((end = buffer.indexOf('\n\n')) >= 0) {
        const frame = buffer.slice(0, end); buffer = buffer.slice(end + 2)
        const lines = frame.split('\n'), id = lines.find(x => x.startsWith('id:'))?.slice(3).trim()
        const data = lines.filter(x => x.startsWith('data:')).map(x => x.slice(5).trimStart()).join('\n')
        if (id && data) onEvent(id, JSON.parse(data))
      }
    }
  } finally { await reader.cancel().catch(() => {}); reader.releaseLock() }
}
