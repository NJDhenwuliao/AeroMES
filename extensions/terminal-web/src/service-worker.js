const CACHE = 'aeromes-terminal-__GENERATION__'
self.addEventListener('install', event => event.waitUntil((async () => {
  const manifest = await (await fetch('/precache.json', { cache: 'no-store' })).json()
  await (await caches.open(CACHE)).addAll(manifest.urls)
  await self.skipWaiting()
})()))
self.addEventListener('activate', event => event.waitUntil((async () => {
  for (const key of await caches.keys()) if (key.startsWith('aeromes-terminal-') && key !== CACHE) await caches.delete(key)
  await self.clients.claim()
})()))
self.addEventListener('fetch', event => {
  const url = new URL(event.request.url)
  if (event.request.method !== 'GET' || url.origin !== self.location.origin || url.pathname.startsWith('/api/') || url.pathname.startsWith('/ext/') || url.pathname.startsWith('/supply-api/')) return
  if (event.request.mode === 'navigate') {
    event.respondWith(fetch(event.request).catch(() => caches.match('/index.html')))
  } else if (url.pathname.startsWith('/assets/')) event.respondWith(caches.match(event.request).then(hit => hit || fetch(event.request)))
})
