<template>
  <div class="student-center">
    <div class="center-header">
      <div>
        <p class="center-kicker">MY CENTER</p>
        <h2 class="center-title">我的中心</h2>
        <p class="center-subtitle">查看我的报名、候补顺序与站内通知。</p>
      </div>
      <el-button :loading="loading" @click="loadAll">刷新</el-button>
    </div>

    <div v-if="error" class="center-error" role="alert">{{ error }}</div>

    <template v-else>
      <section class="center-section">
        <h3 class="section-title">我的报名</h3>
        <el-table :data="registrations" empty-text="暂无报名">
          <el-table-column label="讲座" min-width="180">
            <template #default="{ row }">
              <div class="lecture-title">{{ row.title }}</div>
              <div v-if="row.type" class="lecture-meta">{{ row.type }}</div>
            </template>
          </el-table-column>
          <el-table-column label="开始时间" min-width="150">
            <template #default="{ row }">{{ formatShanghai(row.startAt) }}</template>
          </el-table-column>
          <el-table-column label="结束时间" min-width="150">
            <template #default="{ row }">{{ formatShanghai(row.endAt) }}</template>
          </el-table-column>
          <el-table-column label="地点" min-width="110">
            <template #default="{ row }">{{ row.location || '—' }}</template>
          </el-table-column>
          <el-table-column label="主讲人" min-width="100">
            <template #default="{ row }">{{ row.speaker || '—' }}</template>
          </el-table-column>
          <el-table-column label="来源" width="110">
            <template #default="{ row }">{{ sourceLabel(row.source) }}</template>
          </el-table-column>
          <el-table-column label="报名时间" min-width="150">
            <template #default="{ row }">{{ formatShanghai(row.registeredAt) }}</template>
          </el-table-column>
        </el-table>
      </section>

      <section class="center-section">
        <h3 class="section-title">我的候补</h3>
        <el-table :data="waitlist" empty-text="暂无候补">
          <el-table-column label="讲座" min-width="180">
            <template #default="{ row }">
              <div class="lecture-title">{{ row.title }}</div>
              <div v-if="row.type" class="lecture-meta">{{ row.type }}</div>
            </template>
          </el-table-column>
          <el-table-column label="顺序" width="120">
            <template #default="{ row }">
              <el-tag type="warning" size="small" disable-transitions>第 {{ row.seq }} 位</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="开始时间" min-width="150">
            <template #default="{ row }">{{ formatShanghai(row.startAt) }}</template>
          </el-table-column>
          <el-table-column label="地点" min-width="110">
            <template #default="{ row }">{{ row.location || '—' }}</template>
          </el-table-column>
          <el-table-column label="主讲人" min-width="100">
            <template #default="{ row }">{{ row.speaker || '—' }}</template>
          </el-table-column>
          <el-table-column label="队列" width="100">
            <template #default="{ row }">{{ cohortLabel(row.cohort) }}</template>
          </el-table-column>
          <el-table-column label="加入时间" min-width="150">
            <template #default="{ row }">{{ formatShanghai(row.joinedAt) }}</template>
          </el-table-column>
        </el-table>
      </section>

      <section class="center-section">
        <div class="section-heading">
          <h3 class="section-title">站内通知</h3>
          <el-tag v-if="unreadCount > 0" type="danger" size="small" disable-transitions>
            {{ unreadCount }} 条未读
          </el-tag>
          <span v-else class="all-read">全部已读</span>
        </div>

        <el-empty v-if="notifications.length === 0" description="暂无通知" />
        <ul v-else class="notification-list">
          <li
            v-for="notification in notifications"
            :key="notification.id"
            :class="['notification-item', { unread: !notification.isRead }]"
            @click="openNotification(notification)"
          >
            <span class="notification-dot" :class="{ hidden: notification.isRead }"></span>
            <div class="notification-body">
              <p class="notification-text">{{ notification.text }}</p>
              <p class="notification-time">{{ formatShanghai(notification.createdAt) }}</p>
            </div>
            <el-tag v-if="!notification.isRead" type="warning" size="small" disable-transitions>
              未读
            </el-tag>
          </li>
        </ul>
      </section>
    </template>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElButton, ElEmpty, ElMessage, ElTable, ElTableColumn, ElTag } from 'element-plus'
import 'element-plus/dist/index.css'
import '@/styles/index.css'
import { request, ApiError } from '@/composables/useAuth'

interface MyRegistrationItem {
  lectureId: number
  title: string
  startAt: string
  endAt: string
  location?: string | null
  speaker?: string | null
  type?: string | null
  source: string
  registeredAt: string
}

interface MyWaitlistItem {
  lectureId: number
  title: string
  startAt: string
  endAt: string
  location?: string | null
  speaker?: string | null
  type?: string | null
  seq: number
  cohort: string
  joinedAt: string
}

interface StudentNotification {
  id: number
  text: string
  isRead: boolean
  createdAt: string
}

interface NotificationList {
  unreadCount: number
  items: StudentNotification[]
}

const registrations = ref<MyRegistrationItem[]>([])
const waitlist = ref<MyWaitlistItem[]>([])
const notifications = ref<StudentNotification[]>([])
const unreadCount = ref(0)
const loading = ref(false)
const error = ref('')

async function loadAll() {
  loading.value = true
  error.value = ''
  try {
    const [registrationBody, waitlistBody, notificationBody] = await Promise.all([
      request<MyRegistrationItem[]>('/api/student/registrations'),
      request<MyWaitlistItem[]>('/api/student/waitlist'),
      request<NotificationList>('/api/student/notifications')
    ])
    registrations.value = registrationBody.data ?? []
    waitlist.value = waitlistBody.data ?? []
    notifications.value = notificationBody.data?.items ?? []
    unreadCount.value = notificationBody.data?.unreadCount ?? 0
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

async function openNotification(notification: StudentNotification) {
  // 已读通知重复点击不发请求，也不提示错误（接口本身幂等）。
  if (notification.isRead) {
    return
  }
  try {
    const body = await request<number>(`/api/student/notifications/${notification.id}/read`, {
      method: 'POST'
    })
    notification.isRead = true
    // 后端返回置已读后的最新未读数，直接用于徽标，避免前端自行推断。
    unreadCount.value = typeof body.data === 'number'
      ? body.data
      : Math.max(0, unreadCount.value - 1)
  } catch (e) {
    ElMessage.error(e instanceof ApiError ? e.message : '标记已读失败，请稍后重试')
  }
}

function sourceLabel(source: string): string {
  if (source === 'promoted') {
    return '候补补位'
  }
  if (source === 'transfer') {
    return '名额转让'
  }
  return '直接报名'
}

function cohortLabel(cohort: string): string {
  return cohort === 'front' ? '优先' : '普通'
}

// 规则 7：展示层转 Asia/Shanghai；业务边界判断由后端完成。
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

onMounted(loadAll)
</script>

<style scoped>
.student-center {
  padding: 4px 0;
}

.center-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 20px;
}

.center-kicker {
  margin: 0 0 8px;
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.18em;
  color: #8a8fa3;
}

.center-title {
  margin: 0 0 8px;
  font-family: 'Noto Serif SC', 'Songti SC', 'STSong', 'SimSun', serif;
  font-size: 24px;
  font-weight: 700;
  color: #1f2937;
}

.center-subtitle {
  margin: 0;
  font-size: 14px;
  color: #8a8fa3;
}

.center-error {
  margin-bottom: 16px;
  padding: 12px 16px;
  border-radius: 8px;
  background: #fef2f2;
  color: #dc2626;
  font-size: 13px;
}

.center-section {
  margin-bottom: 28px;
}

.center-section:last-child {
  margin-bottom: 0;
}

.section-heading {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.section-title {
  margin: 0 0 12px;
  font-size: 16px;
  font-weight: 600;
  color: #1f2937;
}

.section-heading .section-title {
  margin-bottom: 0;
}

.all-read {
  font-size: 12px;
  color: #8a8fa3;
}

.lecture-title {
  font-size: 15px;
  font-weight: 600;
  color: #1f2937;
}

.lecture-meta {
  margin-top: 4px;
  font-size: 12px;
  color: #8a8fa3;
}

.notification-list {
  margin: 0;
  padding: 0;
  list-style: none;
  border: 1px solid #e5e7eb;
  border-radius: 10px;
  overflow: hidden;
}

.notification-item {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 14px 16px;
  border-bottom: 1px solid #f1f3f5;
  background: #fff;
}

.notification-item:last-child {
  border-bottom: none;
}

.notification-item.unread {
  background: #fffaf0;
  cursor: pointer;
}

.notification-item.unread:hover {
  background: #fff4e0;
}

.notification-dot {
  width: 8px;
  height: 8px;
  margin-top: 6px;
  border-radius: 50%;
  background: #f59e0b;
  flex: none;
}

.notification-dot.hidden {
  visibility: hidden;
}

.notification-body {
  flex: 1;
  min-width: 0;
}

.notification-text {
  margin: 0;
  font-size: 14px;
  color: #1f2937;
  word-break: break-word;
}

.notification-time {
  margin: 4px 0 0;
  font-size: 12px;
  color: #8a8fa3;
}
</style>
