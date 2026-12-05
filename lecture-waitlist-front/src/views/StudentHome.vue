<template>
  <div class="student-home">
    <div class="list-card">
      <el-tabs v-model="activeTab" class="student-tabs">
        <el-tab-pane label="讲座列表" name="lectures">
          <div class="list-header">
            <div>
              <p class="welcome">STUDENT</p>
              <h2 class="list-title">讲座列表</h2>
              <p class="list-subtitle">查看可报名的讲座与实时剩余名额。</p>
            </div>
            <el-button :loading="loading" @click="loadLectures">刷新</el-button>
          </div>

          <div v-if="error" class="list-error" role="alert">{{ error }}</div>

          <template v-else>
            <el-table :data="lectures" class="lecture-table" empty-text="暂无讲座">
              <el-table-column label="讲座" min-width="200">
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

              <el-table-column label="地点" min-width="120">
                <template #default="{ row }">{{ row.location || '—' }}</template>
              </el-table-column>

              <el-table-column label="主讲人" min-width="100">
                <template #default="{ row }">{{ row.speaker || '—' }}</template>
              </el-table-column>

              <el-table-column label="状态" width="90">
                <template #default="{ row }">
                  <el-tag :type="row.status === '已开始' ? 'success' : 'info'" disable-transitions>
                    {{ row.status }}
                  </el-tag>
                </template>
              </el-table-column>

              <el-table-column label="余量" width="110">
                <template #default="{ row }">
                  <span :class="remainingClass(row)">{{ remainingLabel(row) }}</span>
                </template>
              </el-table-column>

              <el-table-column label="报名状况" min-width="210">
                <template #default="{ row }">
                  <span :class="regStatusClass(row)">{{ regStatusLabel(row) }}</span>
                </template>
              </el-table-column>

              <el-table-column label="操作" width="220" fixed="right">
                <template #default="{ row }">
                  <el-button
                    v-if="canRegister(row)"
                    type="primary"
                    size="small"
                    :loading="registeringId === row.id"
                    @click="register(row)"
                  >报名</el-button>
                  <template v-else-if="canCancel(row)">
                    <el-button
                      type="warning"
                      size="small"
                      :loading="cancellingId === row.id"
                      @click="cancel(row)"
                    >取消报名</el-button>
                    <el-button
                      type="primary"
                      size="small"
                      plain
                      @click="openTransfer(row)"
                    >转让名额</el-button>
                  </template>
                  <el-button
                    v-else-if="canJoinWaitlist(row)"
                    type="primary"
                    size="small"
                    :loading="joiningId === row.id"
                    @click="joinWaitlist(row)"
                  >加入候补</el-button>
                  <el-button
                    v-else-if="canLeaveWaitlist(row)"
                    type="warning"
                    size="small"
                    :loading="leavingId === row.id"
                    @click="leaveWaitlist(row)"
                  >退出候补</el-button>
                </template>
              </el-table-column>
            </el-table>
          </template>
        </el-tab-pane>
        <el-tab-pane label="我的中心" name="center" lazy>
          <StudentCenter />
        </el-tab-pane>
      </el-tabs>
    </div>

    <el-dialog v-model="transferDialogVisible" title="转让报名名额" width="420px">
      <p class="transfer-hint">
        将《{{ transferRow?.title }}》的名额转让给同学后，您将不再占用该名额，受让同学变为已报名。
      </p>
      <el-input
        v-model="transferTarget"
        placeholder="请输入受让同学学号"
        maxlength="50"
        clearable
        @keyup.enter="submitTransfer"
      />
      <template #footer>
        <el-button @click="transferDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="transferSubmitting" @click="submitTransfer">
          确认转让
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElButton, ElDialog, ElInput, ElMessage, ElTable, ElTableColumn, ElTabPane, ElTabs, ElTag } from 'element-plus'
import 'element-plus/dist/index.css'
import '@/styles/index.css'
import StudentCenter from '@/components/StudentCenter.vue'
import { request, ApiError } from '@/composables/useAuth'

interface LectureItem {
  id: number
  title: string
  startAt: string
  endAt: string
  capacity: number
  regOpenAt: string | null
  regDeadline: string
  location?: string | null
  speaker?: string | null
  type?: string | null
  remaining: number
  status: '已发布' | '已开始'
  registered: boolean
  waitlisted: boolean
}

const lectures = ref<LectureItem[]>([])
const activeTab = ref('lectures')
const loading = ref(false)
const error = ref('')
const registeringId = ref<number | null>(null)
const cancellingId = ref<number | null>(null)
const joiningId = ref<number | null>(null)
const leavingId = ref<number | null>(null)
const transferDialogVisible = ref(false)
const transferTarget = ref('')
const transferRow = ref<LectureItem | null>(null)
const transferSubmitting = ref(false)

async function loadLectures() {
  loading.value = true
  error.value = ''
  try {
    const body = await request<LectureItem[]>('/api/lectures')
    lectures.value = body.data ?? []
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

async function register(row: LectureItem) {
  registeringId.value = row.id
  try {
    await request<void>(`/api/lectures/${row.id}/register`, { method: 'POST' })
    ElMessage.success('报名成功')
  } catch (e) {
    ElMessage.error(e instanceof ApiError ? e.message : '报名失败，请稍后重试')
  } finally {
    registeringId.value = null
  }

  // 刷新失败不得覆盖上面的报名成功提示；列表加载错误由 loadLectures 的 error 区展示。
  try {
    await loadLectures()
  } catch {
    // loadLectures 已内部捕获并置 error，这里只做兜底
  }
}

async function cancel(row: LectureItem) {
  cancellingId.value = row.id
  try {
    await request<void>(`/api/lectures/${row.id}/cancel`, { method: 'POST' })
    ElMessage.success('已取消报名')
  } catch (e) {
    ElMessage.error(e instanceof ApiError ? e.message : '取消失败，请稍后重试')
  } finally {
    cancellingId.value = null
  }

  // 取消后刷新列表以更新余量与按钮（失败提示优先于刷新错误区）。
  try {
    await loadLectures()
  } catch {
    // loadLectures 已内部捕获并置 error，这里只做兜底
  }
}

async function joinWaitlist(row: LectureItem) {
  joiningId.value = row.id
  try {
    const body = await request<number>(`/api/lectures/${row.id}/join-waitlist`, { method: 'POST' })
    ElMessage.success(`已加入候补 · 第 ${body.data} 位`)
  } catch (e) {
    ElMessage.error(e instanceof ApiError ? e.message : '加入候补失败，请稍后重试')
  }

  // 加入后刷新列表以更新「已候补」标记（失败提示优先于刷新错误区）；
  // 刷新完成前保持按钮 loading，避免 waitlisted 尚未回填时重复点击再次 POST。
  try {
    await loadLectures()
  } catch {
    // loadLectures 已内部捕获并置 error，这里只做兜底
  } finally {
    joiningId.value = null
  }
}

async function leaveWaitlist(row: LectureItem) {
  leavingId.value = row.id
  try {
    await request<void>(`/api/lectures/${row.id}/leave-waitlist`, { method: 'POST' })
    ElMessage.success('已退出候补')
  } catch (e) {
    ElMessage.error(e instanceof ApiError ? e.message : '退出候补失败，请稍后重试')
  }

  // 退出后刷新列表以更新「已候补」标记（失败提示优先于刷新错误区）；
  // 刷新完成前保持按钮 loading，避免 waitlisted 尚未回填时重复点击再次 POST。
  try {
    await loadLectures()
  } catch {
    // loadLectures 已内部捕获并置 error，这里只做兜底
  } finally {
    leavingId.value = null
  }
}

function openTransfer(row: LectureItem) {
  transferRow.value = row
  transferTarget.value = ''
  transferDialogVisible.value = true
}

async function submitTransfer() {
  if (!transferRow.value) {
    return
  }
  const targetUsername = transferTarget.value.trim()
  if (!targetUsername) {
    ElMessage.warning('请输入受让同学学号')
    return
  }

  transferSubmitting.value = true
  try {
    await request<void>(`/api/lectures/${transferRow.value.id}/transfer`, {
      method: 'POST',
      body: JSON.stringify({ targetUsername })
    })
    ElMessage.success('名额转让成功')
    transferDialogVisible.value = false
  } catch (e) {
    // 失败时保留弹窗，方便修正学号后重试
    ElMessage.error(e instanceof ApiError ? e.message : '转让失败，请稍后重试')
  } finally {
    transferSubmitting.value = false
  }

  try {
    await loadLectures()
  } catch {
    // loadLectures 已内部捕获并置 error，这里只做兜底
  }
}

// 报名中且有余量且未报名且未候补才显示报名按钮（脏态「未满 + 已候补」应走退出候补，避免必得 409）。
function canRegister(row: LectureItem): boolean {
  return !row.registered && !row.waitlisted && regStatus(row).state === 'open' && row.remaining > 0
}

// 已报名且在报名窗口内才显示取消/转让按钮（取消与转让窗口均与报名一致）。
function canCancel(row: LectureItem): boolean {
  return row.registered && regStatus(row).state === 'open'
}

// 满员且未报名且未候补且窗口内才显示「加入候补」（满员/窗口/查重由后端兜底，前端只做展示态派生）。
function canJoinWaitlist(row: LectureItem): boolean {
  return !row.registered && !row.waitlisted && regStatus(row).state === 'open' && row.remaining <= 0
}

// 已候补、未报名且在报名窗口内才显示「退出候补」（窗口/候补状态由后端兜底，前端只做展示态派生）。
function canLeaveWaitlist(row: LectureItem): boolean {
  return row.waitlisted && !row.registered && regStatus(row).state === 'open'
}

// 规则 7：展示层转 Asia/Shanghai；业务边界判断由后端完成，前端只做展示态派生。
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

function remainingLabel(row: LectureItem): string {
  return row.remaining > 0 ? `剩余 ${row.remaining} 人` : '已满'
}

function remainingClass(row: LectureItem): string {
  return `availability ${row.remaining > 0 ? 'open' : 'full'}`
}

type RegStatusState = 'pending' | 'open' | 'closed'

function regStatus(row: LectureItem): { label: string; state: RegStatusState } {
  const now = Date.now()
  const regOpen = row.regOpenAt ? new Date(row.regOpenAt).getTime() : null
  const regDeadline = new Date(row.regDeadline).getTime()

  if (regOpen !== null && now < regOpen) {
    return { label: `报名未开始 · ${formatShanghai(row.regOpenAt!)} 开放`, state: 'pending' }
  }
  if (now >= regDeadline) {
    return { label: '报名已截止', state: 'closed' }
  }
  return { label: '报名中', state: 'open' }
}

function regStatusLabel(row: LectureItem): string {
  if (row.registered) {
    return '已报名'
  }
  if (row.waitlisted) {
    return '已候补'
  }
  return regStatus(row).label
}

function regStatusClass(row: LectureItem): string {
  if (row.waitlisted && !row.registered) {
    return 'availability waitlisted'
  }
  return `availability ${regStatus(row).state}`
}

onMounted(loadLectures)
</script>

<style scoped>
.student-home {
  display: flex;
  justify-content: center;
  padding: 24px;
}

.list-card {
  width: 100%;
  max-width: 1320px;
  padding: 24px 28px;
  background: #fff;
  border: 1px solid #e5e7eb;
  border-radius: 12px;
  box-shadow: 0 8px 30px rgba(15, 40, 70, 0.05);
}

.list-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 24px;
}

.welcome {
  margin: 0 0 8px;
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.18em;
  color: #8a8fa3;
}

.list-title {
  margin: 0 0 8px;
  font-family: 'Noto Serif SC', 'Songti SC', 'STSong', 'SimSun', serif;
  font-size: 28px;
  font-weight: 700;
  color: #1f2937;
}

.list-subtitle {
  margin: 0;
  font-size: 14px;
  color: #8a8fa3;
}

.list-error {
  margin-bottom: 16px;
  padding: 12px 16px;
  border-radius: 8px;
  background: #fef2f2;
  color: #dc2626;
  font-size: 13px;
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

.availability {
  font-weight: 600;
  font-size: 13px;
}

.availability.open {
  color: #16a34a;
}

.availability.full {
  color: #dc2626;
}

.availability.pending,
.availability.closed {
  color: #8a8fa3;
}

.availability.waitlisted {
  color: #d97706;
}

.transfer-hint {
  margin: 0 0 16px;
  font-size: 14px;
  line-height: 1.6;
  color: #4b5563;
}

@media (max-width: 640px) {
  .list-card {
    padding: 20px 16px;
  }
}
</style>
