import http from './http'

/** 生成行程 */
export const createPlan = (payload) => http.post('/plan', payload)

/** 只解析偏好（预览） */
export const parsePreference = (text) => http.get('/plan/parse', { params: { text } })

/** 健康检查 */
export const getHealth = () => http.get('/health')

/** 运维健康度 */
export const getAdminHealth = () => http.get('/admin/health')

/** 静态数据 */
export const getAttractions = (category) =>
  http.get('/data/attractions', { params: category ? { category } : {} })
export const getRestaurants = () => http.get('/data/restaurants')
export const getHotels = () => http.get('/data/hotels')

/** 酒店候选：库里预置 + 可选高德周边搜索 */
export const getHotelOptions = (live = false) =>
  http.get('/hotel/options', { params: { live } })

export const getTestCases = () => http.get('/data/test-cases')
export const getMetro = () => http.get('/data/metro')

/** 高德 POI 搜索（验证 Key 是否可用） */
export const searchPoi = (params) => http.get('/amap/poi', { params })

/** 对比实验 */
export const runExperiment = () => http.post('/experiment/run')
export const getExperimentInfo = () => http.get('/experiment/info')

/** 清空 AI 缓存 */
export const clearAiCache = () => http.post('/admin/cache/ai/clear')
