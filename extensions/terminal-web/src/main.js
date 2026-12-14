import { createApp } from 'vue'
import Workspace from './Workspace.vue'
import { router } from './routes.js'
import './style.css'
import './workspace.css'

const app = createApp(Workspace).use(router)
router.isReady().then(() => app.mount('#app'))
if (import.meta.env.PROD && 'serviceWorker' in navigator) {
  navigator.serviceWorker.register('/sw.js').catch(() => window.dispatchEvent(new Event('shell-cache-failed')))
}
