<template>
  <div class="login-wrap">
    <div class="login-card">
      <div class="login-brand">
        <div class="logo">AE</div>
        <div>
          <div class="brand-title">航空零部件制造执行与进度管理系统</div>
          <div class="brand-sub">AeroMES</div>
        </div>
      </div>

      <el-form :model="form" :rules="rules" ref="formRef" label-position="top" @submit.prevent>
        <el-form-item label="工号" prop="empNo">
          <el-input v-model="form.empNo" placeholder="请输入工号，如 E10031" clearable />
        </el-form-item>
        <el-form-item label="密码" prop="password">
          <el-input v-model="form.password" type="password" placeholder="请输入密码" show-password />
        </el-form-item>
        <el-button type="primary" class="login-btn" :loading="loading" @click="onSubmit">
          登 录
        </el-button>
      </el-form>

      <div class="login-tip">演示管理员：admin / 123456<br>计划员 hanmei、仓库员 wumin：Aero@2026</div>
    </div>
  </div>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/store/user'

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()

const formRef = ref(null)
const loading = ref(false)
const form = reactive({ empNo: 'admin', password: '123456' })

const rules = {
  empNo: [{ required: true, message: '请输入工号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

async function onSubmit() {
  if (!formRef.value) return
  await formRef.value.validate(async (valid) => {
    if (!valid) return
    loading.value = true
    try {
      await userStore.login({ ...form })
      ElMessage.success('登录成功')
      router.replace(route.query.redirect || '/order/part')
    } catch (e) {
      // 错误提示已由拦截器处理
    } finally {
      loading.value = false
    }
  })
}
</script>

<style scoped>
.login-wrap {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #0f4c81 0%, #16659f 55%, #2b8ac4 100%);
}
.login-card {
  width: 400px;
  background: #fff;
  border-radius: 12px;
  padding: 32px 34px 26px;
  box-shadow: 0 14px 40px rgba(0, 0, 0, 0.22);
}
.login-brand {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 26px;
}
.login-brand .logo {
  width: 42px;
  height: 42px;
  border-radius: 9px;
  background: #0f4c81;
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 700;
  font-size: 16px;
}
.login-brand .brand-title {
  font-size: 15px;
  font-weight: 700;
  color: #1c2733;
  line-height: 1.35;
}
.login-brand .brand-sub {
  font-size: 11px;
  color: #7b8a99;
  letter-spacing: 1px;
}
.login-btn {
  width: 100%;
  height: 40px;
  margin-top: 6px;
  font-size: 15px;
  letter-spacing: 4px;
  background: #0f4c81;
  border-color: #0f4c81;
}
.login-tip {
  margin-top: 16px;
  font-size: 12px;
  color: #7b8a99;
  text-align: center;
}
</style>
