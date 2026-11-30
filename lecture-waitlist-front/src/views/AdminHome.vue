<template>
  <div class="admin-home">
    <div class="publish-card">
      <p class="welcome">ADMIN</p>
      <h2 class="publish-title">发布讲座</h2>
      <p class="publish-subtitle">填写讲座信息，发布后学生即可浏览报名。</p>

      <el-form label-position="top" class="publish-form">
        <el-form-item label="标题" required>
          <el-input v-model="title" placeholder="例如：数据库系统导论" maxlength="200" />
        </el-form-item>

        <div class="form-row">
          <el-form-item label="开始时间" required class="form-col">
            <el-date-picker
              v-model="startAt"
              type="datetime"
              placeholder="选择开始时间"
              format="YYYY-MM-DD HH:mm"
            />
          </el-form-item>

          <el-form-item label="结束时间" required class="form-col">
            <el-date-picker
              v-model="endAt"
              type="datetime"
              placeholder="选择结束时间"
              format="YYYY-MM-DD HH:mm"
            />
          </el-form-item>
        </div>

        <el-form-item label="容量" required>
          <el-input-number v-model="capacity" :min="1" :step="1" :step-strictly="true" class="capacity-input" />
        </el-form-item>

        <el-form-item label="报名开始时间（可选，留空即发布后立即开放报名）">
          <el-date-picker
            v-model="regOpenAt"
            type="datetime"
            placeholder="选择报名开始时间"
            format="YYYY-MM-DD HH:mm"
          />
        </el-form-item>

        <el-form-item label="报名截止（自动派生 = 开始前 30 分钟）">
          <div class="deadline-display">{{ deadlineLabel }}</div>
        </el-form-item>

        <el-form-item label="地点（可选）">
          <el-input v-model="location" placeholder="例如：一教 101" maxlength="200" />
        </el-form-item>

        <el-form-item label="主讲人（可选）">
          <el-input v-model="speaker" placeholder="例如：张三" maxlength="100" />
        </el-form-item>

        <el-form-item label="类型（可选）">
          <el-input v-model="type" placeholder="例如：讲座 / 培训 / 答疑" maxlength="50" />
        </el-form-item>

        <div class="publish-error" role="alert">{{ error }}</div>

        <el-button
          type="primary"
          size="large"
          :loading="submitting"
          class="publish-submit"
          @click="onSubmit"
        >
          {{ submitting ? '发布中…' : '发布讲座' }}
        </el-button>
      </el-form>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElForm, ElFormItem, ElInput, ElInputNumber, ElDatePicker, ElButton, ElMessage } from 'element-plus'
import 'element-plus/dist/index.css'
import '@/styles/index.css'
import { request, ApiError } from '@/composables/useAuth'

const title = ref('')
const startAt = ref<Date | null>(null)
const endAt = ref<Date | null>(null)
const capacity = ref<number>()
const regOpenAt = ref<Date | null>(null)
const location = ref('')
const speaker = ref('')
const type = ref('')

const error = ref('')
const submitting = ref(false)

function pad(n: number): string {
  return String(n).padStart(2, '0')
}

function formatDateTime(d: Date): string {
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

// 规则 15：前端只做展示层时间转换，业务边界判断一律由后端完成。
const deadlineLabel = computed(() => {
  if (!startAt.value) return '选择开始时间后自动计算'
  const deadline = new Date(startAt.value.getTime() - 30 * 60 * 1000)
  return formatDateTime(deadline)
})

async function onSubmit() {
  error.value = ''
  submitting.value = true
  try {
    await request<unknown>('/api/admin/lectures', {
      method: 'POST',
      body: JSON.stringify({
        title: title.value,
        startAt: startAt.value ? startAt.value.toISOString() : null,
        endAt: endAt.value ? endAt.value.toISOString() : null,
        capacity: capacity.value ?? null,
        regOpenAt: regOpenAt.value ? regOpenAt.value.toISOString() : null,
        location: location.value.trim() ? location.value : null,
        speaker: speaker.value.trim() ? speaker.value : null,
        type: type.value.trim() ? type.value : null
      })
    })
    ElMessage.success('发布成功')
    resetForm()
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '发布失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}

function resetForm() {
  title.value = ''
  startAt.value = null
  endAt.value = null
  capacity.value = undefined
  regOpenAt.value = null
  location.value = ''
  speaker.value = ''
  type.value = ''
}
</script>

<style scoped>
.admin-home {
  display: flex;
  justify-content: center;
  padding: 24px;
}

.publish-card {
  width: 100%;
  max-width: 720px;
  padding: 32px 40px;
  background: #fff;
  border: 1px solid #e5e7eb;
  border-radius: 12px;
  box-shadow: 0 8px 30px rgba(15, 40, 70, 0.05);
}

.welcome {
  margin: 0 0 8px;
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.18em;
  color: #8a8fa3;
}

.publish-title {
  margin: 0 0 8px;
  font-family: 'Noto Serif SC', 'Songti SC', 'STSong', 'SimSun', serif;
  font-size: 28px;
  font-weight: 700;
  color: #1f2937;
}

.publish-subtitle {
  margin: 0 0 24px;
  font-size: 14px;
  color: #8a8fa3;
}

.publish-form :deep(.el-form-item) {
  margin-bottom: 20px;
}

.form-row {
  display: flex;
  gap: 16px;
}

.form-col {
  flex: 1 1 50%;
}

.capacity-input {
  width: 160px;
}

.publish-form :deep(.el-date-editor) {
  width: 100%;
}

.deadline-display {
  min-height: 32px;
  line-height: 32px;
  padding: 0 12px;
  border-radius: 6px;
  background: #f3f6fb;
  color: #45617c;
  font-size: 14px;
}

.publish-error {
  min-height: 20px;
  font-size: 13px;
  line-height: 20px;
  color: #dc2626;
}

.publish-submit {
  width: 100%;
  height: 48px;
  margin-top: 8px;
  border-radius: 8px;
  font-size: 15px;
  letter-spacing: 0.06em;
}

@media (max-width: 640px) {
  .form-row {
    flex-direction: column;
    gap: 0;
  }
}
</style>
