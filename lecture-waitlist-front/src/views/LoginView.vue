<template>
  <div class="login">
    <h2>登录</h2>
    <!-- 登录页外壳：表单可见；实际鉴权在 Story F-2 实现 -->
    <form class="login-form" @submit.prevent="onSubmit">
      <label>
        用户名
        <input v-model="username" type="text" placeholder="学号 / 管理员账号" autocomplete="username" />
      </label>
      <label>
        密码
        <input v-model="password" type="password" placeholder="密码" autocomplete="current-password" />
      </label>
      <button type="submit">登录</button>
    </form>
    <p class="hint">（鉴权功能在后续故事 0-2 实现）</p>
  </div>
</template>

<script setup lang="ts">
import { ref } from 'vue'

const username = ref('')
const password = ref('')

function onSubmit() {
  // 登录逻辑留待 Story F-2
  console.log('登录外壳提交：', username.value)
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
.hint {
  margin-top: 12px;
  color: #9ca3af;
  font-size: 13px;
}
</style>
