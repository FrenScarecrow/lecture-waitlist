<template>
  <div class="app">
    <header class="app-header">
      <h1>讲座报名与候补系统</h1>
      <div v-if="user" class="user-area">
        <span class="user-name">{{ user.name }}（{{ user.role === 'admin' ? '管理员' : '学生' }}）</span>
        <button type="button" class="logout" @click="onLogout">登出</button>
      </div>
    </header>
    <main class="app-main">
      <router-view />
    </main>
  </div>
</template>

<script setup lang="ts">
import { useRouter } from 'vue-router'
import { useAuth } from '@/composables/useAuth'

const router = useRouter()
const { user, logout } = useAuth()

async function onLogout() {
  await logout()
  await router.push({ name: 'login' })
}
</script>

<style scoped>
.app-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 24px;
  border-bottom: 1px solid #e5e7eb;
}
.app-header h1 {
  margin: 0;
  font-size: 20px;
}
.user-area {
  display: flex;
  align-items: center;
  gap: 12px;
}
.user-name {
  font-size: 14px;
  color: #374151;
}
.logout {
  padding: 6px 10px;
  border: 1px solid #d1d5db;
  border-radius: 4px;
  background: #fff;
  cursor: pointer;
}
.app-main {
  padding: 24px;
}
</style>
