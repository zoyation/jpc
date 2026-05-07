import { createRouter, createWebHistory } from 'vue-router'

const routes = [
  {
    path: '/',
    redirect: '/dashboard'
  },
  {
    path: '/dashboard',
    name: 'Dashboard',
    component: () => import('@/views/Dashboard.vue')
  },
  {
    path: '/proxy-servers',
    name: 'ProxyServers',
    component: () => import('@/views/ProxyServers.vue')
  },
  {
    path: '/rules',
    name: 'Rules',
    component: () => import('@/views/Rules.vue')
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

export default router
