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

        <el-tab-pane label="讲座总览" name="overview">
          <p class="welcome">OVERVIEW</p>
          <h2 class="publish-title">讲座总览</h2>
          <p class="publish-subtitle">全部讲座（含已结束），可按行直接进入容量调整、候补审计与名单导出。</p>

          <el-button
            type="primary"
            :loading="overviewLoading"
            :disabled="overviewLoading"
            class="overview-refresh"
            @click="loadOverview"
          >
            {{ overviewLoading ? '加载中…' : '刷新总览' }}
          </el-button>

          <div class="publish-error" role="alert">{{ overviewError }}</div>

          <el-table
            v-if="!overviewError"
            :data="overviewItems"
            class="overview-table"
            :empty-text="overviewLoading ? '加载中…' : '暂无讲座'"
          >
            <el-table-column prop="id" label="讲座 id" width="90" />
            <el-table-column label="标题" min-width="160">
              <template #default="{ row }">{{ row.title }}</template>
            </el-table-column>
            <el-table-column label="开始时间" min-width="150">
              <template #default="{ row }">{{ formatShanghai(row.startAt) }}</template>
            </el-table-column>
            <el-table-column label="结束时间" min-width="150">
              <template #default="{ row }">{{ formatShanghai(row.endAt) }}</template>
            </el-table-column>
            <el-table-column prop="capacity" label="容量" width="80" />
            <el-table-column label="状态" width="90">
              <template #default="{ row }">{{ row.status }}</template>
            </el-table-column>
            <el-table-column prop="registeredCount" label="报名数" width="90" />
            <el-table-column prop="waitlistedCount" label="候补数" width="90" />
            <el-table-column label="操作" min-width="280">
              <template #default="{ row }">
                <div class="overview-actions">
                  <el-button link type="primary" class="overview-action" @click="openResize(row.id)">
                    容量调整
                  </el-button>
                  <el-button link type="primary" class="overview-action" @click="openAudit(row.id)">
                    候补审计
                  </el-button>
                  <el-button link type="primary" class="overview-action" @click="openExport(row.id)">
                    导出名单
                  </el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="容量调整" name="resize">
          <p class="welcome">CAPACITY</p>
          <h2 class="publish-title">容量调整</h2>
          <p class="publish-subtitle">调整讲座容量：扩容按候补顺序自动补位；缩容把后报名者转入候补队首。</p>

          <el-form label-position="top" class="publish-form">
            <div class="form-row">
              <el-form-item label="讲座 id" required class="form-col">
                <el-input-number
                  v-model="resizeLectureId"
                  :min="1"
                  :step="1"
                  :step-strictly="true"
                  class="resize-id-input"
                />
              </el-form-item>

              <el-form-item label="新容量" required class="form-col">
                <el-input-number
                  v-model="resizeCapacity"
                  :min="1"
                  :step="1"
                  :step-strictly="true"
                  class="resize-capacity-input"
                />
              </el-form-item>
            </div>

            <div class="publish-error" role="alert">{{ resizeError }}</div>

            <el-button
              type="primary"
              size="large"
              :loading="resizeLoading"
              class="publish-submit"
              @click="onResize"
            >
              {{ resizeLoading ? '调整中…' : '调整容量' }}
            </el-button>
          </el-form>

          <div v-if="resizeResult" class="resize-result" role="status" aria-live="polite">
            <div class="resize-result-line">
              容量 {{ resizeResult.previousCapacity }} → {{ resizeResult.capacity }}
            </div>
            <div class="resize-result-line">
              报名 {{ resizeResult.registeredCount }} 人，候补 {{ resizeResult.waitlistedCount }} 人
            </div>
            <div class="resize-result-line">
              本次补位 {{ resizeResult.promotedCount }} 人，转入候补 {{ resizeResult.movedCount }} 人
            </div>
          </div>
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

        <el-tab-pane label="关键操作日志" name="audit-logs">
          <p class="welcome">LOGS</p>
          <h2 class="publish-title">关键操作日志</h2>
          <p class="publish-subtitle">按讲座与动作筛选，按时间倒序查看发布、报名、候补等关键操作及快照。</p>

          <el-form label-position="top" class="publish-form">
            <div class="form-row">
              <el-form-item label="讲座 id（可选）" class="form-col">
                <el-input
                  v-model="logLectureId"
                  placeholder="留空即全部讲座"
                  clearable
                  class="audit-id-input"
                />
              </el-form-item>

              <el-form-item label="动作（可选）" class="form-col">
                <el-select v-model="logAction" placeholder="全部动作" clearable class="log-action-select">
                  <el-option label="全部动作" value="" />
                  <el-option
                    v-for="action in LOG_ACTIONS"
                    :key="action"
                    :label="ACTION_LABELS[action]"
                    :value="action"
                  />
                </el-select>
              </el-form-item>
            </div>

            <div class="publish-error" role="alert">{{ logError }}</div>

            <el-button
              type="primary"
              size="large"
              :loading="logLoading"
              class="publish-submit"
              @click="onLogSearch"
            >
              {{ logLoading ? '查询中…' : '查询日志' }}
            </el-button>
          </el-form>

          <el-table
            v-if="logItems.length"
            :data="logItems"
            class="audit-table"
            row-key="id"
          >
            <el-table-column type="expand">
              <template #default="{ row }">
                <div class="log-detail">
                  <div>
                    <div class="log-detail-label">before</div>
                    <pre class="log-pre">{{ prettyJson(row.before) }}</pre>
                  </div>
                  <div>
                    <div class="log-detail-label">after</div>
                    <pre class="log-pre">{{ prettyJson(row.after) }}</pre>
                  </div>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="时间" min-width="160">
              <template #default="{ row }">{{ formatShanghai(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column label="讲座" min-width="160">
              <template #default="{ row }">{{ lectureLabel(row) }}</template>
            </el-table-column>
            <el-table-column label="动作" width="100">
              <template #default="{ row }">{{ ACTION_LABELS[row.action] || row.action }}</template>
            </el-table-column>
            <el-table-column label="操作人" min-width="140">
              <template #default="{ row }">{{ actorLabel(row) }}</template>
            </el-table-column>
            <el-table-column label="顺序" width="80">
              <template #default="{ row }">{{ row.seq ?? '—' }}</template>
            </el-table-column>
            <el-table-column label="队列" width="120">
              <template #default="{ row }">{{ cohortLabel(row.cohort) }}</template>
            </el-table-column>
            <el-table-column label="排序时间" min-width="160">
              <template #default="{ row }">{{ row.sortTs ? formatShanghai(row.sortTs) : '—' }}</template>
            </el-table-column>
          </el-table>

          <p v-else-if="logQueried && !logLoading && !logError" class="log-empty">暂无日志</p>

          <el-button
            v-if="logNextCursor != null"
            :loading="logLoadingMore"
            :disabled="logLoading"
            class="log-more"
            @click="onLogLoadMore"
          >
            {{ logLoadingMore ? '加载中…' : '加载更多' }}
          </el-button>
        </el-tab-pane>
      </el-tabs>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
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
  ElSelect,
  ElOption,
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

interface AdminLectureOverviewItem {
  id: number
  title: string
  startAt: string
  endAt: string
  capacity: number
  status: string
  registeredCount: number
  waitlistedCount: number
}

const overviewItems = ref<AdminLectureOverviewItem[]>([])
const overviewError = ref('')
const overviewLoading = ref(false)

// 4-1：全部讲座（含已结束）只读总览；时间由后端按 UTC 返回，这里只做展示层转换（规则 15）。
async function loadOverview() {
  overviewError.value = ''
  overviewLoading.value = true
  try {
    const body = await request<AdminLectureOverviewItem[]>('/api/admin/lectures')
    overviewItems.value = body.data ?? []
  } catch (e) {
    overviewItems.value = []
    overviewError.value = e instanceof ApiError ? e.message : '加载失败，请稍后重试'
  } finally {
    overviewLoading.value = false
  }
}

onMounted(loadOverview)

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

interface ResizeCapacityResult {
  lectureId: number
  previousCapacity: number
  capacity: number
  registeredCount: number
  waitlistedCount: number
  promotedCount: number
  movedCount: number
}

const resizeLectureId = ref<number>()
const resizeCapacity = ref<number>()
const resizeResult = ref<ResizeCapacityResult | null>(null)
const resizeError = ref('')
const resizeLoading = ref(false)

const exportLectureId = ref<number>()
const exportError = ref('')
const exportLoading = ref(false)

interface AuditLogView {
  id: number
  createdAt: string
  actorId: number | null
  actorType: string
  actorUsername: string | null
  actorName: string | null
  lectureId: number | null
  lectureTitle: string | null
  action: string
  seq: number | null
  cohort: string | null
  sortTs: string | null
  before: string | null
  after: string | null
}

interface AuditLogPage {
  items: AuditLogView[]
  nextCursor: number | null
}

const LOG_ACTIONS = ['publish', 'resize', 'register', 'join', 'cancel', 'promote', 'leave', 'clear'] as const

const ACTION_LABELS: Record<string, string> = {
  publish: '发布讲座(publish)',
  resize: '调整容量(resize)',
  register: '报名(register)',
  join: '加入候补(join)',
  cancel: '取消报名(cancel)',
  promote: '补位(promote)',
  leave: '退出候补(leave)',
  clear: '清空候补(clear)'
}

const logLectureId = ref('')
const logAction = ref('')
const logItems = ref<AuditLogView[]>([])
const logNextCursor = ref<number | null>(null)
const logAppliedQuery = ref('')
const logQueried = ref(false)
const logError = ref('')
const logLoading = ref(false)
const logLoadingMore = ref(false)
// 请求序号：筛选变化/再次查询时自增，旧响应返回后据此丢弃，避免覆盖或追加到新列表。
let logRequestSeq = 0

// 筛选变化后旧结果不再对应当前条件：重置游标并清空已加载列表，同时作废进行中的请求。
watch([logLectureId, logAction], () => {
  logRequestSeq++
  logLoading.value = false
  logLoadingMore.value = false
  logItems.value = []
  logNextCursor.value = null
  logAppliedQuery.value = ''
  logQueried.value = false
  logError.value = ''
})

// 讲座 id 或时点改动后清空旧结果，避免把上一次查询的数据误读为当前条件的结果。
watch([auditLectureId, auditAt], () => {
  auditResult.value = null
})

watch([resizeLectureId, resizeCapacity], () => {
  resizeResult.value = null
  resizeError.value = ''
})

// 4-1 总览行入口：切到对应 tab、预填该讲座 id，并清空该 tab 上次的结果与错误。
function openResize(id: number) {
  resizeLectureId.value = id
  resizeCapacity.value = undefined
  resizeResult.value = null
  resizeError.value = ''
  activeTab.value = 'resize'
}

function openAudit(id: number) {
  auditLectureId.value = id
  auditAt.value = null
  auditResult.value = null
  auditError.value = ''
  activeTab.value = 'audit'
}

function openExport(id: number) {
  exportLectureId.value = id
  exportError.value = ''
  activeTab.value = 'export'
}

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
    const body = await request<{ id: number }>('/api/admin/lectures', {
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
    // 4-1：发布成功回显后端生成的讲座 id，并刷新总览以包含新讲座。
    ElMessage.success(`发布成功，讲座 id：${body.data.id}`)
    resetForm()
    await loadOverview()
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

// 3-3：actor_type='system' 或操作人信息缺失时统一显示「系统」。
function actorLabel(row: AuditLogView): string {
  if (row.actorType === 'system') return '系统'
  const name = row.actorName || ''
  const username = row.actorUsername || ''
  if (name && username) return `${name}（${username}）`
  return name || username || '系统'
}

function lectureLabel(row: AuditLogView): string {
  if (row.lectureTitle) return row.lectureTitle
  return row.lectureId == null ? '—' : `#${row.lectureId}`
}

function cohortLabel(cohort: string | null): string {
  if (cohort === 'front') return '插队(front)'
  if (cohort === 'normal') return '正常(normal)'
  return '—'
}

// 快照按 JSON pretty-print；非法 JSON 回退原文，避免整行无法阅读。
function prettyJson(raw: string | null): string {
  if (raw == null || raw === '') return '—'
  try {
    return JSON.stringify(JSON.parse(raw), null, 2)
  } catch {
    return raw
  }
}

function parseLogLectureId(): number | null | 'invalid' {
  const raw = logLectureId.value.trim()
  if (!raw) return null
  if (!/^\d+$/.test(raw)) return 'invalid'
  const id = Number(raw)
  return Number.isSafeInteger(id) && id >= 1 ? id : 'invalid'
}

async function fetchLogPage(baseQuery: string, cursor: number | null): Promise<AuditLogPage> {
  const params = new URLSearchParams(baseQuery)
  if (cursor != null) params.set('cursor', String(cursor))
  const query = params.toString()
  const body = await request<AuditLogPage>(`/api/admin/audit-logs${query ? `?${query}` : ''}`)
  return body.data
}

async function onLogSearch() {
  logError.value = ''
  const lectureId = parseLogLectureId()
  if (lectureId === 'invalid') {
    logError.value = '请输入有效的讲座 id'
    return
  }

  const params = new URLSearchParams()
  if (lectureId != null) params.set('lectureId', String(lectureId))
  if (logAction.value) params.set('action', logAction.value)
  const baseQuery = params.toString()

  const seq = ++logRequestSeq
  logLoading.value = true
  try {
    const page = await fetchLogPage(baseQuery, null)
    if (seq !== logRequestSeq) return
    logAppliedQuery.value = baseQuery
    logItems.value = page.items
    logNextCursor.value = page.nextCursor
    logQueried.value = true
  } catch (e) {
    if (seq !== logRequestSeq) return
    logItems.value = []
    logNextCursor.value = null
    logAppliedQuery.value = ''
    logQueried.value = true
    logError.value = e instanceof ApiError ? e.message : '查询失败，请稍后重试'
  } finally {
    if (seq === logRequestSeq) {
      logLoading.value = false
    }
  }
}

async function onLogLoadMore() {
  if (logNextCursor.value == null) return
  logError.value = ''
  const seq = ++logRequestSeq
  logLoadingMore.value = true
  try {
    const page = await fetchLogPage(logAppliedQuery.value, logNextCursor.value)
    if (seq !== logRequestSeq) return
    logItems.value = [...logItems.value, ...page.items]
    logNextCursor.value = page.nextCursor
  } catch (e) {
    if (seq !== logRequestSeq) return
    logError.value = e instanceof ApiError ? e.message : '加载更多失败，请稍后重试'
  } finally {
    if (seq === logRequestSeq) {
      logLoadingMore.value = false
    }
  }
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

// 3-1：容量调整走 JSON envelope；扩容自动补位、缩容把后报名者转入候补队首。
async function onResize() {
  resizeError.value = ''
  const id = resizeLectureId.value
  if (id == null || !Number.isInteger(id) || id < 1) {
    resizeError.value = '请输入有效的讲座 id'
    return
  }
  const capacity = resizeCapacity.value
  if (capacity == null || !Number.isInteger(capacity) || capacity < 1) {
    resizeError.value = '请输入有效的新容量（≥1 的整数）'
    return
  }

  resizeLoading.value = true
  try {
    const body = await request<ResizeCapacityResult>(`/api/admin/lectures/${id}/capacity`, {
      method: 'PUT',
      body: JSON.stringify({ capacity })
    })
    resizeResult.value = body.data
    ElMessage.success('容量调整成功')
    // 4-1：容量调整会改变报名/候补/容量，刷新总览保持与后端口径一致。
    await loadOverview()
  } catch (e) {
    resizeResult.value = null
    resizeError.value = e instanceof ApiError ? e.message : '调整失败，请稍后重试'
  } finally {
    resizeLoading.value = false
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

.resize-id-input {
  width: 160px;
}

.resize-capacity-input {
  width: 160px;
}

.resize-result {
  margin-top: 20px;
  padding: 16px;
  border: 1px solid #e5e7eb;
  border-radius: 8px;
  background: #f7f9fc;
  color: #334155;
  font-size: 14px;
  line-height: 1.8;
}

.audit-table {
  margin-top: 20px;
}

.overview-refresh {
  margin-bottom: 12px;
}

.overview-table {
  margin-top: 8px;
}

.overview-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  white-space: nowrap;
}

.overview-actions .overview-action {
  margin: 0;
}

.log-action-select {
  width: 100%;
}

.log-detail {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 8px 12px;
}

.log-detail-label {
  margin-bottom: 6px;
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.08em;
  color: #8a8fa3;
}

.log-pre {
  margin: 0;
  max-height: 240px;
  overflow: auto;
  padding: 12px;
  border: 1px solid #e5e7eb;
  border-radius: 8px;
  background: #f7f9fc;
  color: #334155;
  font-family: 'JetBrains Mono', 'Fira Code', Consolas, 'Courier New', monospace;
  font-size: 12px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
}

.log-empty {
  margin-top: 20px;
  font-size: 14px;
  color: #8a8fa3;
  text-align: center;
}

.log-more {
  width: 100%;
  margin-top: 16px;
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
