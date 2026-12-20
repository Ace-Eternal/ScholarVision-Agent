<script setup lang="ts">
import { ref, watch } from 'vue'
import AccountForm from './components/AccountForm.vue'
import { state, username, logout, recheck } from './api/session'
import { BookOpen, Activity } from 'lucide-vue-next'
import ReportForm from './components/ReportForm.vue'
import ReportHistory from './components/ReportHistory.vue'

const latestReportId = ref<number>()
watch(state, value => {
  if (value !== 'active') latestReportId.value = undefined
})
</script>

<template>
  <header><nav><span class="logo"><BookOpen /></span>ScholarVision <small>V0.2a</small>
    <span class="mode"><Activity :size="16"/> 本地模拟模式</span>
    <template v-if="state === 'active'">
      <strong :title="username">{{ username }}</strong>
      <button @click="logout">退出登录</button>
    </template>
  </nav></header>
  <main v-if="state === 'guest'"><AccountForm /></main>
  <main v-else-if="state !== 'active'">
    <section aria-live="polite">
      <h2 v-if="state === 'leaving'">正在退出登录…</h2>
      <template v-else-if="state === 'retryLogout'">
        <p role="alert">暂时无法确认会话已撤销，请恢复连接后重试。</p>
        <button @click="logout">重试退出</button>
      </template>
      <template v-else>
        <p role="alert">会话服务暂不可用，请稍后重试。</p>
        <button @click="recheck">重新加载</button>
        <button @click="logout">退出登录</button>
      </template>
    </section>
  </main>
  <main v-else>
    <div class="intro">
      <h1>学术报告分析</h1>
      <p>选择演讲视频与配套论文，写下你想核对的问题。</p>
      <svg viewBox="0 0 350 100" aria-hidden="true">
        <path v-for="i in 19" :key="i" :d="`M0 65 C90 ${115-i*6},90 ${-55+i*9},180 50 S270 ${125-i*8},350 38`" />
      </svg>
    </div>
    <ReportForm @created="latestReportId = $event" />
    <ReportHistory :key="latestReportId" />
  </main>
</template>

<style scoped>
nav strong { font-size:14px; max-width:24%; letter-spacing:0; margin-left:10px }
nav button, .logo { flex:none }
section { margin-top:36px }
@media(max-width:700px) {
  nav { font-size:18px; gap:6px }
  nav strong { margin-left:auto }
  nav small { display:none }
}
</style>
