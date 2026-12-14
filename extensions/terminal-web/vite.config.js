import { createRequire } from 'node:module'
import { readFileSync, writeFileSync, readdirSync } from 'node:fs'
import { resolve, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'
import { createHash } from 'node:crypto'

const here = dirname(fileURLToPath(import.meta.url))
const course = createRequire(resolve(here, '../../aero-web/package.json'))
const vue = course('@vitejs/plugin-vue')

export default {
  plugins: [vue.default(), {
    name: 'terminal-offline-shell',
    closeBundle() {
      const root = resolve(here, 'dist')
      const urls = ['/index.html', ...readdirSync(resolve(root, 'assets')).map(name => '/assets/' + name)]
      const generation = createHash('sha256').update(urls.map(url => readFileSync(root + url)).join('')).digest('hex').slice(0, 16)
      writeFileSync(resolve(root, 'precache.json'), JSON.stringify({ urls }))
      const worker = readFileSync(resolve(here, 'src/service-worker.js'), 'utf8').replace('__GENERATION__', generation)
      writeFileSync(resolve(root, 'sw.js'), worker)
    }
  }],
  resolve: { alias: {
    vue: course.resolve('vue/dist/vue.esm-bundler.js'),
    'vue-router': course.resolve('vue-router/dist/vue-router.mjs'),
    '@element-plus/icons-vue': course.resolve('@element-plus/icons-vue/dist/index.js'),
  } },
  server: { host: '127.0.0.1', port: 5175, strictPort: true, fs: { allow: [here, resolve(here, '../../aero-web/node_modules')] },
    proxy: { '/api': 'http://127.0.0.1:8080', '/ext': 'http://127.0.0.1:8091', '/supply-api': 'http://127.0.0.1:8094' } },
  build: { outDir: 'dist' }
}
