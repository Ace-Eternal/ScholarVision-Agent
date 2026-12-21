import axios, { type AxiosRequestConfig } from 'axios'
import { ref } from 'vue'

interface Login {
  token: string
  expiresIn: number
  user: { id: number; username: string }
}

export const username = ref('')
export const userId = ref<number>()
export const notice = ref('')
export const state = ref<'guest' | 'active' | 'unavailable' | 'leaving' | 'retryLogout'>('guest')
const channel = typeof BroadcastChannel === 'function' ? new BroadcastChannel('sv-session') : null
let token = ''
let deadline = 0
let expiry: number | undefined
let requests = new AbortController()

// 切换身份时取消旧请求，防止延迟返回的响应影响新的账号。
function cancelRequests() {
  requests.abort()
  requests = new AbortController()
}

function clear(message: string) {
  cancelRequests()
  window.clearTimeout(expiry)
  token = ''
  username.value = ''
  userId.value = undefined
  state.value = 'guest'
  notice.value = message
}

export async function authenticate(register: boolean, name: string, password: string) {
  const body = { username: name.trim(), password }
  if (register) {
    await axios.post('/api/user/register', body, { timeout: 10000 })
    notice.value = '注册成功，请登录。'
    return
  }
  const started = Date.now()
  const { data } = await axios.post<Login>('/api/user/login', body, { timeout: 10000 })
  clear('')
  token = data.token
  username.value = data.user.username
  userId.value = data.user.id
  deadline = started + data.expiresIn * 1000
  expiry = window.setTimeout(() => clear('登录已过期，请重新登录。'), deadline - Date.now())
  state.value = 'active'
}

export async function authorized<T>(config: AxiosRequestConfig, operation?: AbortSignal): Promise<T> {
  const { signal } = requests
  if (!token || Date.now() >= deadline) {
    clear('登录已过期，请重新登录。')
    throw new axios.CanceledError()
  }
  try {
    const result = await axios.request<T>({
      timeout: 10000, ...config, signal: operation ? AbortSignal.any([signal, operation]) : signal,
      headers: { ...config.headers, Authorization: 'Bearer ' + token }
    })
    signal.throwIfAborted()
    return result.data
  } catch (error) {
    signal.throwIfAborted()
    if (axios.isAxiosError(error)) {
      if (error.response?.status === 401) clear('登录已失效，请重新登录。')
      if (error.response?.status === 503 && error.response.data?.code === 'SESSION_UNAVAILABLE') {
        cancelRequests()
        state.value = state.value === 'leaving' ? 'retryLogout' : 'unavailable'
      }
    }
    throw error
  }
}

export async function logout() {
  cancelRequests()
  const { signal } = requests
  state.value = 'leaving'
  try {
    await authorized({ method: 'post', url: '/api/user/logout' })
    clear('已退出登录。')
    channel?.postMessage('recheck')
  } catch {
    if (token && !signal.aborted) state.value = 'retryLogout'
  }
}

export async function recheck() {
  if (state.value !== 'active' && state.value !== 'unavailable') return
  const { signal } = requests
  try {
    await authorized({ url: '/api/reports' })
    if (!signal.aborted) state.value = 'active'
  } catch {
    if (!signal.aborted) {
      cancelRequests()
      state.value = 'unavailable'
    }
  }
}

// 标签间仅传递重新验证通知，各标签继续使用自己的内存令牌。
if (channel) channel.onmessage = recheck
window.addEventListener('pageshow', event => {
  if (event.persisted) void recheck()
})
