import { createRouter, createWebHashHistory } from 'vue-router'
import LoginView from '@/views/LoginView.vue'
import StudentHome from '@/views/StudentHome.vue'
import AdminHome from '@/views/AdminHome.vue'
import { useAuth } from '@/composables/useAuth'

// 规则 15：hash 模式，避免 history 模式下刷新子路由 404
const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    { path: '/', redirect: '/login' },
    { path: '/login', name: 'login', component: LoginView },
    { path: '/student', name: 'student', component: StudentHome, meta: { requiresAuth: true } },
    { path: '/admin', name: 'admin', component: AdminHome, meta: { requiresAuth: true, requiresAdmin: true } },
    // 未知路由兜底：统一回登录页，已登录用户由守卫转向对应角色首页
    { path: '/:pathMatch(.*)*', redirect: '/login' }
  ]
})

router.beforeEach(async (to) => {
  const { user, ensureLoaded } = useAuth()
  await ensureLoaded()

  if (to.meta.requiresAuth && !user.value) {
    return { name: 'login' }
  }
  if (to.meta.requiresAdmin && user.value?.role !== 'admin') {
    return { name: 'student' }
  }
  if (to.name === 'login' && user.value) {
    return user.value.role === 'admin' ? { name: 'admin' } : { name: 'student' }
  }
  return true
})

export default router
