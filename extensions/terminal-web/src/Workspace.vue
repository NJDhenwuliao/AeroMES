<template>
  <a class="workspace-skip" href="#workspace-content">跳至业务内容</a>
  <header class="workspace-header">
    <div class="workspace-topline">
      <RouterLink class="workspace-brand" :to="{name:'terminal'}">
        <span class="workspace-mark"><Operation aria-hidden="true" /></span>
        <span><strong>AeroMES</strong><small>生产与供料工作台</small></span>
      </RouterLink>
      <div class="workspace-account">
        <span class="connect workspace-network" role="status"><i :class="{offline: !online}"></i>{{online ? '在线' : '离线'}}</span>
        <template v-if="identity">
          <div class="workspace-identity"><strong>{{identity.empName || identity.empNo}}</strong><small>{{roleNames}}<template v-if="identity.workshop"> · {{identity.workshop}}</template></small></div>
          <button class="workspace-signout" type="button" @click="logout" :aria-label="'退出 '+identity.empName" title="退出登录"><SwitchButton aria-hidden="true"/><span>退出</span></button>
        </template>
      </div>
    </div>
    <nav v-if="identity" class="workspace-nav" aria-label="模块导航">
      <RouterLink v-for="item in modules" :key="item.name" :to="{name:item.name}">
        <component :is="item.icon" aria-hidden="true"/><span>{{item.label}}</span>
      </RouterLink>
    </nav>
  </header>
  <main v-if="!identity" id="workspace-content" class="workspace-login">
    <section class="login-card">
      <p class="eyebrow">AEROMES / 工作台</p>
      <h1>登录工作台</h1>
      <p class="muted">使用课程系统账号登录。</p>
      <form @submit.prevent="login">
        <label>登录名 / 工号<input v-model.trim="credentials.empNo" required autocomplete="username"></label>
        <label>密码<input v-model="credentials.password" type="password" required autocomplete="current-password"></label>
        <p v-if="notice" class="notice" role="alert">{{notice}}</p>
        <button class="primary" :disabled="busy || !online">{{busy?'正在登录…':route.meta.enter || '进入工作台'}}</button>
      </form>
    </section>
  </main>
  <main v-else id="workspace-content" class="workspace-content" tabindex="-1">
    <RouterView v-slot="{Component, route: view}">
      <component :is="Component" :key="view.fullPath.split('#')[0]" />
    </RouterView>
  </main>
</template>

<script setup>
import {computed,onMounted,onBeforeUnmount,reactive,ref,watchEffect} from 'vue'
import {useRoute} from 'vue-router'
import {Operation,SwitchButton} from '@element-plus/icons-vue'
import {identity,signIn,signOut} from './session.js'
import {modules} from './routes.js'

const route=useRoute()
const labels={ADMIN:'管理员',PLANNER:'计划员',WAREHOUSE:'仓库管理员',TEAM_LEADER:'班组长',OPERATOR:'操作工',QC:'检验员',SUPERVISOR:'主管'}
const roleNames=computed(()=>identity.value?.roles.map(r=>labels[r] || r).join(' / '))
const credentials=reactive({empNo:'',password:''}),busy=ref(false),online=ref(navigator.onLine),notice=ref('')
const network=()=>{online.value=navigator.onLine}
async function login(){
  if(busy.value || !online.value || !credentials.empNo)return
  busy.value=true
  notice.value=''
  try{await signIn(credentials.empNo,credentials.password)}
  catch(error){notice.value=error.message}
  finally{busy.value=false;credentials.password=''}
}
function logout(){
  signOut()
  credentials.empNo=''
  notice.value=''
}
watchEffect(()=>{document.title=route.meta.label?route.meta.label+' | AeroMES':'AeroMES 工作台'})
onMounted(()=>{window.addEventListener('online',network);window.addEventListener('offline',network)})
onBeforeUnmount(()=>{window.removeEventListener('online',network);window.removeEventListener('offline',network)})
</script>
