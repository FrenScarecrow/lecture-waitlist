<template>
  <div class="admin-home">
    <div class="admin-card">
      <el-tabs v-model="activeTab" class="admin-tabs">
        <el-tab-pane label="发布讲座" name="publish">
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
        </el-tab-pane>

        <el-tab-pane label="候补顺序审计" name="audit">
          <p class="welcome">AUDIT</p>
          <h2 class="publish-title">候补顺序审计</h2>
          <p class="publish-subtitle">输入讲座 id 与可选时点（Asia/Shanghai），还原该时点的候补顺序。</p>

          <el-form label-position="top" class="publish-form">
            <div class="form-row">
              <el-form-item label="讲座 id" required class="form-col">
                <el-input-number
                  v-model="auditLectureId"
                  :min="1"
                  :step="1"
                  :step-strictly="true"
                  class="audit-id-input"
                />
              </el-form-item>

              <el-form-item label="时点（可选，留空即当前时刻，Asia/Shanghai）" class="form-col">
                <el-date-picker
                  v-model="auditAt"
                  type="datetime"
                  placeholder="选择时点"
                  format="YYYY-MM-DD HH:mm"
                  clearable
                />
              </el-form-item>
            </div>

            <div class="publish-error" role="alert">{{ auditError }}</div>

            <el-button
              type="primary"
              size="large"
              :loading="auditLoading"
              class="publish-submit"
              @click="onAuditQuery"
            >
              {{ auditLoading ? '查询中…' : '查询候补顺序' }}
            </el-button>
          </el-form>

          <el-table
            v-if="auditResult"
            :data="auditResult.entries"
            class="audit-table"
            empty-text="该时点候补队列为空"
          >
            <el-table-column prop="seq" label="顺序" width="80" />
            <el-table-column label="学号" min-width="120">
              <template #default="{ row }">{{ row.username || '—' }}</template>
            </el-table-column>
            <el-table-column label="姓名" min-width="120">
              <template #default="{ row }">{{ row.name || '—' }}</template>
            </el-table-column>
            <el-table-column label="队列" width="100">
              <template #default="{ row }">{{ row.cohort === 'front' ? '插队(front)' : '正常(normal)' }}</template>
            </el-table-column>
            <el-table-column label="加入时间" min-width="160">
              <template #default="{ row }">{{ formatShanghai(row.joinedAt) }}</template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="报名名单导出" name="export">
          <p class="welcome">EXPORT</p>
          <h2 class="publish-title">报名名单导出</h2>
          <p class="publish-subtitle">输入讲座 id，下载 CSV 名单（报名者在前，候补者按顺序在后）。</p>

          <el-form label-position="top" class="publish-form">
            <el-form-item label="讲座 id" required>
              <el-input-number
                v-model="exportLectureId"
                :min="1"
                :step="1"
                :step-strictly="true"
                class="export-id-input"
              />
            </el-form-item>

            <div class="publish-error" role="alert">{{ exportError }}</div>

            <el-button
              type="primary"
              size="large"
              :loading="exportLoading"
              class="publish-submit"
              @click="onExport"
            >
              {{ exportLoading ? '导出中…' : '导出 CSV' }}
            </el-button>
          </el-form>
        </el-tab-pane>
      </el-tabs>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import {
  ElForm,
  ElFormItem,
  ElInput,
  ElInputNumber,
  ElDatePicker,
  ElButton,
  ElMessage,
  ElTable,
  ElTableColumn,
  ElTabPane,
  ElTabs
} from 'element-plus'
import 'element-plus/dist/index.css'
import '@/styles/index.css'
import { request, ApiError } from '@/composables/useAuth'

const activeTab = ref('publish')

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

interface WaitlistOrderEntry {
  seq: number
  studentId: number
  username?: string | null
  name?: string | null
  cohort: string
  sortTs: string
  joinedAt: string
}

interface WaitlistOrderView {
  lectureId: number
  at: string
  entries: WaitlistOrderEntry[]
}

const auditLectureId = ref<number>()
const auditAt = ref<Date | null>(null)
const auditResult = ref<WaitlistOrderView | null>(null)
const auditError = ref('')
const auditLoading = ref(false)

const exportLectureId = ref<number>()
const exportError = ref('')
const exportLoading = ref(false)

// 讲座 id 或时点改动后清空旧结果，避免把上一次查询的数据误读为当前条件的结果。
watch([auditLectureId, auditAt], () => {
  auditResult.value = null
})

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

// 规则 7/15：时点按 Asia/Shanghai 墙钟解释后转 UTC 发送（后端一律 UTC 比较与回放）。
function shanghaiWallClockToUtcIso(d: Date): string {
  return new Date(Date.UTC(
    d.getFullYear(),
    d.getMonth(),
    d.getDate(),
    d.getHours(),
    d.getMinutes() - 8 * 60
  )).toISOString()
}

// 规则 7/15：结果时间由 UTC 转 Asia/Shanghai 展示。
const shanghaiDateTime = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hour12: false
})

function formatShanghai(iso: string): string {
  return shanghaiDateTime.format(new Date(iso))
}

async function onAuditQuery() {
  auditError.value = ''
  const id = auditLectureId.value
  if (id == null || !Number.isInteger(id) || id < 1) {
    auditError.value = '请输入有效的讲座 id'
    return
  }

  auditLoading.value = true
  try {
    const at = auditAt.value
      ? `?at=${encodeURIComponent(shanghaiWallClockToUtcIso(auditAt.value))}`
      : ''
    const body = await request<WaitlistOrderView>(`/api/admin/lectures/${id}/waitlist-audit${at}`)
    auditResult.value = body.data
  } catch (e) {
    auditResult.value = null
    auditError.value = e instanceof ApiError ? e.message : '查询失败，请稍后重试'
  } finally {
    auditLoading.value = false
  }
}

// 3-2：CSV 是附件下载，不走 JSON envelope，故用原生 fetch 取 blob；失败响应仍解析 envelope 文案。
async function onExport() {
  exportError.value = ''
  const id = exportLectureId.value
  if (id == null || !Number.isInteger(id) || id < 1) {
    exportError.value = '请输入有效的讲座 id'
    return
  }

  exportLoading.value = true
  try {
    const res = await fetch(`/api/admin/lectures/${id}/registrations.csv`, {
      credentials: 'same-origin'
    })
    if (!res.ok) {
      let code = 'ERROR'
      let message = `导出失败（HTTP ${res.status}）`
      try {
        const body = (await res.json()) as { code?: string; message?: string }
        if (body.code) code = body.code
        if (body.message) message = body.message
      } catch {
        // 非 JSON 错误体：沿用状态码文案
      }
      throw new ApiError(code, message, res.status)
    }

    const blob = await res.blob()
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `lecture-${id}-registrations.csv`
    document.body.appendChild(link)
    link.click()
    link.remove()
    // 延迟释放，避免部分浏览器在 click() 返回后仍读取 blob 导致下载被取消。
    setTimeout(() => URL.revokeObjectURL(url), 0)
  } catch (e) {
    exportError.value = e instanceof ApiError ? e.message : '导出失败，请稍后重试'
  } finally {
    exportLoading.value = false
  }
}
</script>

<style scoped>
.admin-home {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 24px;
}

.admin-card {
  width: 100%;
  max-width: 960px;
  padding: 24px 28px;
  background: #fff;
  border: 1px solid #e5e7eb;
  border-radius: 12px;
  box-shadow: 0 8px 30px rgba(15, 40, 70, 0.05);
}

.admin-tabs :deep(.el-tabs__header) {
  margin-bottom: 24px;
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

.audit-id-input {
  width: 160px;
}

.export-id-input {
  width: 160px;
}

.audit-table {
  margin-top: 20px;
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
