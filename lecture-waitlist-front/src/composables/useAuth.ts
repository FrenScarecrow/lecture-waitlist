import { ref } from 'vue'

export interface CurrentUser {
  username: string
  name: string
  role: 'student' | 'admin'
}

interface ApiEnvelope<T> {
  code: string
  message: string
  data: T
}

export class ApiError extends Error {
  code: string
  status: number

  constructor(code: string, message: string, status: number) {
    super(message)
    this.name = 'ApiError'
    this.code = code
    this.status = status
  }
}

/**
 * 会话状态源（模块级单例，App.vue / 路由守卫 / 登录页共享同一份状态）。
 * 规则 15：只经 /api/** 调后端；规则 8：envelope {code,message,data}。
 */
const user = ref<CurrentUser | null>(null)
let initialized = false
let pending: Promise<void> | null = null

async function request<T>(url: string, init: RequestInit = {}): Promise<ApiEnvelope<T>> {
  const headers = new Headers(init.headers)
  if (!headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json')
  }
  const res = await fetch(url, { credentials: 'same-origin', ...init, headers })
  let body: ApiEnvelope<T>
  try {
    body = (await res.json()) as ApiEnvelope<T>
  } catch {
    body = { code: 'ERROR', message: '网络错误', data: null as unknown as T }
  }
  if (!res.ok) {
    throw new ApiError(body.code ?? 'ERROR', body.message ?? '请求失败', res.status)
  }
  return body
}

async function ensureLoaded(): Promise<void> {
  if (initialized) return
  if (pending) return pending
  pending = (async () => {
    try {
      const body = await request<CurrentUser>('/api/auth/me')
      user.value = body.data
    } catch {
      user.value = null
    } finally {
      initialized = true
      pending = null
    }
  })()
  return pending
}

async function login(username: string, password: string): Promise<CurrentUser> {
  const body = await request<CurrentUser>('/api/auth/login', {
    method: 'POST',
    body: JSON.stringify({ username, password })
  })
  user.value = body.data
  initialized = true
  return body.data
}

async function logout(): Promise<void> {
  try {
    await request<void>('/api/auth/logout', { method: 'POST' })
  } finally {
    user.value = null
  }
}

export function useAuth() {
  return { user, ensureLoaded, login, logout }
}
