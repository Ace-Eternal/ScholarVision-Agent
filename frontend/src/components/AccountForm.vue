<script setup lang="ts">
import { ref } from 'vue'
import axios from 'axios'
import { ArrowRight, Eye, EyeOff, BookOpenText } from 'lucide-vue-next'
import { authenticate, notice } from '../api/session'

const register = ref(false)
const busy = ref(false)
const name = ref('')
const password = ref('')
const show = ref(false)
const error = ref('')

function switchMode() {
  register.value = !register.value
  show.value = false
  password.value = ''
  notice.value = error.value = ''
}

async function submit() {
  if (busy.value) return
  busy.value = true
  error.value = notice.value = ''
  try {
    await authenticate(register.value, name.value, password.value)
    password.value = ''
    show.value = register.value = false
  } catch (e) {
    const result = axios.isAxiosError(e) ? e.response : undefined
    switch (result?.status) {
      case 401: error.value = '用户名或密码错误，请重新输入。'; break
      case 409: error.value = '用户名已被注册，请换一个名称。'; break
      case 429: {
        const wait = Number(result.headers['retry-after'])
        error.value = wait > 0 ? `尝试次数过多，请在 ${wait} 秒后重试。` : '尝试次数过多，请稍后重试。'
        break
      }
      case 503: error.value = '会话服务暂不可用，请稍后重试。'; break
      default: error.value = result?.data?.message || '暂时无法连接服务，请稍后重试。'
    }
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="access">
    <div class="welcome">
      <span><BookOpenText :size="18"/> ScholarVision</span>
      <h1>学术报告分析</h1>
      <p>对照演讲视频和论文原文，核对实验数据、梳理研究结论。登录后可查看自己的历史报告。</p>
      <svg viewBox="0 0 420 128" aria-hidden="true">
        <path v-for="i in 24" :key="i" :d="`M0 ${60+i*2} C90 ${180-i*5} 115 ${-98+i*8} 210 64 S335 ${160-i*8} 420 ${30+i*2}`"/>
      </svg>
    </div>
    <form @submit.prevent="submit">
      <h2>{{ register ? '创建账号' : '登录账号' }}</h2>
      <p>{{ register ? '请使用 3–32 位字母、数字或下划线作为用户名。' : '登录仅在当前页面有效，刷新后需重新登录。' }}</p>
      <label for="username">用户名</label>
      <input v-model="name" id="username" name="username" required autocomplete="username" :disabled="busy"
             :pattern="register ? '[A-Za-z0-9_]{3,32}' : undefined" placeholder="请输入用户名" />
      <label for="password">密码</label>
      <div class="secret">
        <input v-model="password" :type="show ? 'text' : 'password'" id="password" name="password" required
               :minlength="register ? 12 : undefined" :maxlength="register ? 128 : undefined"
               :autocomplete="register ? 'new-password' : 'current-password'" :disabled="busy"
               :placeholder="register ? '请输入 12–128 位密码' : '请输入密码'" />
        <button type="button" :aria-label="show ? '隐藏密码' : '显示密码'" @click="show = !show">
          <EyeOff v-if="show"/><Eye v-else/>
        </button>
      </div>
      <p v-if="error" role="alert">{{ error }}</p>
      <p v-else-if="notice" role="status">{{ notice }}</p>
      <button type="submit" :disabled="busy">{{ busy ? '提交中…' : register ? '注册' : '登录' }}<ArrowRight/></button>
      <div class="switch">
        {{ register ? '已有账号？' : '没有账号？' }}
        <button type="button" :disabled="busy" @click="switchMode">{{ register ? '去登录' : '去注册' }}</button>
      </div>
    </form>
  </div>
</template>

<style scoped>
.access { display:grid; grid-template-columns:1fr 1fr; align-items:center; gap:9%; margin:clamp(44px,10vh,120px) 0 }
.welcome span,.switch { display:flex; align-items:center; color:#08796f; gap:8px }
.welcome h1 { margin:12px 0; font-size:clamp(28px,4vw,41px) }
.welcome p { max-width:360px; font-size:16px; line-height:1.95 }
.welcome > svg { width:100%; fill:none; stroke:#269688; opacity:.68; margin-top:25px; mask-image:linear-gradient(90deg,transparent,black 25%,black 78%,transparent) }
form { margin:0; padding:32px; box-shadow:0 14px 42px #1534450a }
h2 { font-size:23px }
form p { margin-top:8px; font-size:14px }
label { display:block; margin:20px 0 6px }
input { display:block; width:100%; padding:11px 13px; border:1px solid #cbdcde; border-radius:9px; font:inherit; color:inherit; outline-color:#08796f }
.secret { position:relative }
.secret input { padding-right:44px }
.secret button { position:absolute; top:0; right:0; height:100%; padding:14px }
button[type=submit] { width:100%; justify-content:center; padding:12px; margin-top:24px; background:#08796f; color:white; border-radius:9px; font-size:16px }
button:disabled { opacity:.65 }
.switch { justify-content:center; margin-top:14px; color:#607682; font-size:14px; gap:0 }
[role=status] { color:#08796f }
@media(max-width:700px) {
  .access { display:block; max-width:430px; margin:24px auto }
  .welcome span,.welcome > svg { display:none }
  .welcome p { font-size:14px; margin-bottom:22px }
  form { padding:22px }
}
</style>
