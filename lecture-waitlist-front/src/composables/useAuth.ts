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

export async function request<T>(url: string, init: RequestInit = {}): Promise<ApiEnvelope<T>> {
  const headers = new Headers(init.headers)
  if (!headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json')
  }
  let res: Response
  try {
    res = await fetch(url, { credentials: 'same-origin', ...init, headers })
  } catch {
    throw new ApiError('NETWORK', '网络错误', 0)
  }
  let body: ApiEnvelope<T> | null = null
  try {
    body = (await res.json()) as ApiEnvelope<T>
  } catch {
    // 非 JSON 响应体：按状态分别处理
  }
  if (!res.ok) {
    throw new ApiError(body?.code ?? 'ERROR', body?.message ?? `请求失败（HTTP ${res.status}）`, res.status)
  }
  if (body == null) {
    throw new ApiError('BAD_RESPONSE', '响应解析失败', res.status)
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
      initialized = true
    } catch (err) {
      user.value = null
      if (err instanceof ApiError && err.status === 401) {
        // 只有明确的未认证才终结探测；网络/服务端瞬时错误留待下次导航重试
        initialized = true
      }
    } finally {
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
  } catch {
    // 登出接口失败不阻断本地登出：前端必须回到登录页
  } finally {
    user.value = null
  }
}

export function useAuth() {
  return { user, ensureLoaded, login, logout }
}
