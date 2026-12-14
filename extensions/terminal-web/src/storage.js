const DB = 'aeromes-extension-terminal-v1'
let connection
function open() {
  return connection ||= new Promise((resolve, reject) => {
    const req = indexedDB.open(DB, 2)
    let cancelled=false
    req.onupgradeneeded = () => {
      const commands=req.result.objectStoreNames.contains('commands') ? req.transaction.objectStore('commands') : req.result.createObjectStore('commands', { keyPath: 'id' })
      if(!commands.indexNames.contains('ownerId'))commands.createIndex('ownerId','ownerId')
      if(!req.result.objectStoreNames.contains('snapshots'))req.result.createObjectStore('snapshots', { keyPath: 'key' })
    }
    req.onsuccess = () => {if(cancelled){req.result.close();return}req.result.onversionchange=()=>{req.result.close();connection=null};resolve(req.result)}
    req.onblocked = () => {cancelled=true;connection=null;reject(new Error('本机数据库需要升级，请关闭其他旧版终端标签页后重试'))}
    req.onerror = () => {connection=null;reject(req.error)}
  })
}
async function run(store, mode, action) {
  const db = await open()
  return new Promise((resolve, reject) => {
    const tx = db.transaction(store, mode), request = action(tx.objectStore(store))
    tx.oncomplete = () => resolve(request.result)
    tx.onerror = () => reject(tx.error)
    tx.onabort = () => reject(tx.error || new Error('本机存储失败'))
  })
}
export const saveCommand = command => run('commands', 'readwrite', store => store.put(JSON.parse(JSON.stringify(command))))
export async function commandsFor(ownerId) {
  return (await run('commands', 'readonly', store => store.index('ownerId').getAll(String(ownerId))))
    .sort((a, b) => a.capturedAt.localeCompare(b.capturedAt))
}
export const saveSnapshot = (owner, woNo, data) => run('snapshots', 'readwrite', store => store.put({ key: owner + ':' + woNo, ...JSON.parse(JSON.stringify(data)), cachedAt: new Date().toISOString() }))
export const readSnapshot = (owner, woNo) => run('snapshots', 'readonly', store => store.get(owner + ':' + woNo))
