import { createRouter, createWebHistory } from 'vue-router'

// 页面统一挂在 /jpc/ 前缀下，与后端静态资源路径一致
const routes = [
  {
    path: '/',
    // 配置页面即应用首页
    redirect: '/proxy-config'
  },
  {
    path: '/proxy-config',
    name: 'ProxyConfig',
    component: () => import('@/views/ProxyServers.vue')
  },
  {
    path: '/dashboard',
    name: 'Dashboard',
    component: () => import('@/views/Dashboard.vue')
  },
  {
    path: '/about',
    name: 'About',
    component: () => import('@/views/About.vue')
  },
  {
    path: '/jrp',
    name: 'JRP',
    component: () => import('@/views/JRP.vue')
  }
]

const router = createRouter({
  history: createWebHistory('/jpc/'),
  routes
})

export default router
