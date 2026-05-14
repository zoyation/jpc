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
    path: '/proxy-config',
    name: 'ProxyConfig',
    component: () => import('@/views/ProxyServers.vue')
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
  history: createWebHistory(),
  routes
})

export default router
