<template>
  <div class="login">
    <h2>登录</h2>
    <form class="login-form" @submit.prevent="onSubmit">
      <label>
        用户名
        <input v-model="username" type="text" placeholder="学号 / 管理员账号" autocomplete="username" />
      </label>
      <label>
        密码
        <input v-model="password" type="password" placeholder="密码" autocomplete="current-password" />
      </label>
      <button type="submit" :disabled="submitting">{{ submitting ? '登录中…' : '登录' }}</button>
    </form>
    <p v-if="error" class="error">{{ error }}</p>
  </div>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuth, ApiError } from '@/composables/useAuth'

const router = useRouter()
const { login } = useAuth()

const username = ref('')
const password = ref('')
const error = ref('')
const submitting = ref(false)

async function onSubmit() {
  error.value = ''
  submitting.value = true
  try {
    const current = await login(username.value, password.value)
    await router.push(current.role === 'admin' ? { name: 'admin' } : { name: 'student' })
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '登录失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.login {
  max-width: 360px;
  margin: 0 auto;
}
.login-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.login-form label {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 14px;
}
.login-form input {
  padding: 8px 10px;
  border: 1px solid #d1d5db;
  border-radius: 4px;
}
.login-form button {
  padding: 8px 12px;
  border: none;
  border-radius: 4px;
  background: #2563eb;
  color: #fff;
  cursor: pointer;
}
.login-form button:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}
.error {
  margin-top: 12px;
  color: #dc2626;
  font-size: 13px;
}
</style>
