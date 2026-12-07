import axios from 'axios'
import { ElMessage } from 'element-plus'

/**
 * axios 实例：统一解包后端 {code, message, data} 协议。
 * code === 0 才 resolve，其余统一弹错并 reject。
 */
const http = axios.create({
  baseURL: '/api',
  timeout: 60000
})

http.interceptors.response.use(
  (response) => {
    const body = response.data
    if (body && typeof body.code === 'number') {
      if (body.code === 0) {
        return body.data
      }
      ElMessage.error(body.message || '请求失败')
      return Promise.reject(new Error(body.message || '请求失败'))
    }
    return body
  },
  (error) => {
    const msg = error?.response?.data?.message || error.message || '网络请求失败'
    ElMessage.error(msg)
    return Promise.reject(error)
  }
)

export default http
