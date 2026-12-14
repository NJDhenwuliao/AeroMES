import axios from 'axios'
import { ElMessage } from 'element-plus'
import { getToken, clearToken } from '@/utils/auth'

const http = axios.create({
  baseURL: '/api',
  timeout: 20000,
  headers: { 'Content-Type': 'application/json;charset=UTF-8' }
})

// 请求拦截：带 JWT
http.interceptors.request.use(
  (config) => {
    const token = getToken()
    if (token) {
      config.headers['Authorization'] = 'Bearer ' + token
    }
    return config
  },
  (error) => Promise.reject(error)
)

// 响应拦截：统一拆 Result<T>
http.interceptors.response.use(
  (response) => {
    const body = response.data
    // 非统一返回体（文件流等）直接透传
    if (body === null || typeof body !== 'object' || !('code' in body)) {
      return body
    }
    if (body.code === 0) {
      return body
    }
    if (body.code === 1002) {
      clearToken()
      ElMessage.error(body.msg || '登录已失效，请重新登录')
      if (location.hash.indexOf('/login') < 0) {
        location.hash = '#/login'
      }
    } else {
      ElMessage.error(body.msg || '请求失败')
    }
    return Promise.reject(new Error(body.msg || '请求失败'))
  },
  (error) => {
    const status = error.response && error.response.status
    if (status === 401) {
      clearToken()
      location.hash = '#/login'
    }
    ElMessage.error(
      (error.response && error.response.data && error.response.data.msg) ||
        error.message ||
        '网络异常'
    )
    return Promise.reject(error)
  }
)

export default http
