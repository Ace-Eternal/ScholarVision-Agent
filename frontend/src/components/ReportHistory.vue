<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { RefreshCw, Inbox } from 'lucide-vue-next'
import { listReports } from '../api/report'
import type { ReportSummary } from '../types/report'

const reports = ref<ReportSummary[]>([])
const state = ref<'loading' | 'ready' | 'error'>('loading')

async function refresh() {
  state.value = 'loading'
  try {
    reports.value = await listReports()
    state.value = 'ready'
  } catch {
    state.value = 'error'
  }
}

onMounted(refresh)
</script>

<template>
  <section aria-live="polite">
    <div class="title">
      <h2>历史报告</h2>
      <button :disabled="state === 'loading'" @click="refresh"><RefreshCw/>刷新</button>
    </div>
    <p v-if="state === 'loading'">正在查询…</p>
    <p v-else-if="state === 'error'" role="alert">查询失败，请检查后端与数据库连接后刷新。</p>
    <p v-else-if="!reports.length" class="empty"><Inbox/>暂无历史报告</p>
    <article v-else v-for="item in reports" :key="item.id">
      <strong>#{{ item.id }}　{{ item.question }}</strong>
      <p>{{ item.videoName }} · {{ item.paperName }} · {{ item.analysisMode }} · {{ item.createdAt.replace('T', ' ') }}</p>
    </article>
  </section>
</template>
