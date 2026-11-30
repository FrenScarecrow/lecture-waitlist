<template>
  <div class="login-page">
    <aside class="login-visual">
      <div class="visual-content">
        <p class="brand">LECTURE ACCESS</p>
        <h1 class="visual-title">把报名的事，<br />收进<span class="accent">一个入口。</span></h1>
        <p class="visual-desc">
          讲座报名与候补队列。一次登录，查看自己的报名与候补位置；<br />
          每一次补位，都有据可查。
        </p>
        <ul class="features">
          <li>学号登录，报名与候补状态集中查看</li>
          <li>满员自动进入候补，按加入顺序补位</li>
          <li>补位、退出、清空全程留痕，可追溯</li>
        </ul>
      </div>
      <div class="visual-deco" aria-hidden="true"></div>
    </aside>

    <main class="login-form-panel">
      <form class="login-card" @submit.prevent="onSubmit">
        <p class="welcome">WELCOME BACK</p>
        <h2 class="login-title">登录</h2>
        <p class="login-subtitle">请使用你的账号进入工作台</p>

        <div class="field">
          <label class="field-label" for="login-username">学号</label>
          <el-input
            id="login-username"
            v-model="username"
            :prefix-icon="User"
            placeholder="请输入学号"
            size="large"
            autocomplete="username"
          />
        </div>

        <div class="field">
          <label class="field-label" for="login-password">密码</label>
          <el-input
            id="login-password"
            v-model="password"
            type="password"
            :prefix-icon="Lock"
            placeholder="请输入密码"
            size="large"
            show-password
            autocomplete="current-password"
          />
        </div>

        <div class="login-error" role="alert">{{ error }}</div>

        <el-button
          native-type="submit"
          type="primary"
          size="large"
          :loading="submitting"
          class="login-submit"
        >
          {{ submitting ? '登录中…' : '登录' }}
          <el-icon v-if="!submitting" class="el-icon--right"><ArrowRight /></el-icon>
        </el-button>
      </form>
    </main>
  </div>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElInput, ElButton, ElIcon } from 'element-plus'
import { User, Lock, ArrowRight } from '@element-plus/icons-vue'
import 'element-plus/dist/index.css'
import '@/styles/index.css'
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

<style>
.login-page {
  position: fixed;
  inset: 0;
  z-index: 20;
  display: flex;
  overflow: hidden;
  background: #fff;
}

/* ===== 左：视觉区 ===== */
.login-visual {
  position: relative;
  flex: 0 0 53%;
  display: flex;
  align-items: center;
  overflow: hidden;
  background: linear-gradient(160deg, #eaf3fd 0%, #cfe4fa 100%);
}

.visual-content {
  position: relative;
  z-index: 1;
  width: 100%;
  max-width: 600px;
  padding: 48px 7vw;
  color: #123b63;
}

.brand {
  margin: 0 0 28px;
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.2em;
  text-transform: uppercase;
  color: #3b82f6;
}

.visual-title {
  margin: 0 0 24px;
  font-family: 'Noto Serif SC', 'Songti SC', 'STSong', 'SimSun', serif;
  font-size: 56px;
  font-weight: 700;
  line-height: 1.25;
  color: #123b63;
}

.visual-title .accent {
  color: #3b82f6;
}

.visual-desc {
  margin: 0 0 36px;
  font-size: 14px;
  line-height: 1.8;
  color: #45617c;
}

.features {
  margin: 0;
  padding: 0;
  list-style: none;
}

.features li {
  position: relative;
  margin-bottom: 8px;
  padding-left: 30px;
  font-size: 14px;
  line-height: 28px;
  color: #2e4a6b;
}

.features li::before {
  content: '';
  position: absolute;
  left: 0;
  top: 5px;
  width: 18px;
  height: 18px;
  box-sizing: border-box;
  border: 1.5px solid rgba(59, 130, 246, 0.85);
  border-radius: 50%;
}

.features li::after {
  content: '';
  position: absolute;
  left: 7px;
  top: 12px;
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: #3b82f6;
}

.visual-deco {
  position: absolute;
  right: -160px;
  bottom: -160px;
  width: 640px;
  height: 640px;
  border-radius: 50%;
  pointer-events: none;
  background:
    repeating-linear-gradient(0deg, rgba(59, 130, 246, 0.06) 0 1px, transparent 1px 52px),
    repeating-linear-gradient(90deg, rgba(59, 130, 246, 0.06) 0 1px, transparent 1px 52px),
    radial-gradient(
      circle at center,
      transparent 0 118px,
      rgba(59, 130, 246, 0.16) 118px 120px,
      transparent 120px 196px,
      rgba(59, 130, 246, 0.14) 196px 198px,
      transparent 198px 276px,
      rgba(59, 130, 246, 0.12) 276px 278px,
      transparent 278px 356px
    );
}

/* ===== 右：表单区 ===== */
.login-form-panel {
  flex: 1 1 47%;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 48px;
  background: #fff;
}

.login-card {
  width: 100%;
  max-width: 420px;
}

.welcome {
  margin: 0 0 12px;
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.18em;
  text-transform: uppercase;
  color: #8a8fa3;
}

.login-title {
  margin: 0 0 8px;
  font-family: 'Noto Serif SC', 'Songti SC', 'STSong', 'SimSun', serif;
  font-size: 40px;
  font-weight: 700;
  color: #1f2937;
}

.login-subtitle {
  margin: 0 0 32px;
  font-size: 14px;
  color: #8a8fa3;
}

.field {
  margin-bottom: 20px;
}

.field-label {
  display: block;
  margin-bottom: 8px;
  font-size: 13px;
  color: #5b6472;
}

.login-card .el-input__wrapper {
  height: 48px;
  border-radius: 8px;
  box-shadow: 0 0 0 1px #dde6f1 inset;
  transition: box-shadow 0.15s ease;
}

.login-card .el-input__wrapper.is-focus {
  box-shadow: 0 0 0 1px #3b82f6 inset;
}

.login-card .el-input__inner {
  color: #1f2937;
}

.login-card .el-input__prefix,
.login-card .el-input__suffix {
  color: #8a97a6;
}

.login-error {
  min-height: 20px;
  font-size: 13px;
  line-height: 20px;
  color: #dc2626;
}

.login-submit {
  width: 100%;
  height: 52px;
  margin-top: 28px;
  border-radius: 8px;
  font-size: 16px;
  letter-spacing: 0.08em;
}

@media (max-width: 900px) {
  .login-visual {
    display: none;
  }
  .login-form-panel {
    flex: 1 1 100%;
  }
}
</style>
