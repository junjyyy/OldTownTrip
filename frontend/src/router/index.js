import { createRouter, createWebHistory } from 'vue-router'

/**
 * 三个页面：
 * /plan       —— 偏好输入 + 行程展示（主页面）
 * /data       —— 静态知识库浏览（答辩时说明"数据是真的"）
 * /experiment —— 对比实验（6 用例 × 3 算法 × 7 指标）
 */
const routes = [
  { path: '/', redirect: '/plan' },
  {
    path: '/plan',
    name: 'plan',
    component: () => import('../views/PlanView.vue'),
    meta: { title: '行程规划' }
  },
  {
    path: '/data',
    name: 'data',
    component: () => import('../views/DataView.vue'),
    meta: { title: '知识库' }
  },
  {
    path: '/experiment',
    name: 'experiment',
    component: () => import('../views/ExperimentView.vue'),
    meta: { title: '对比实验' }
  }
]

export default createRouter({
  history: createWebHistory(),
  routes
})
