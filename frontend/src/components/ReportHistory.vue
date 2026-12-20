<script setup lang="ts">
import { ref, onMounted } from 'vue'
import axios from 'axios'
import { RefreshCw, Inbox } from 'lucide-vue-next'
import { getReport, listReports } from '../api/report'
import type { ReportDetail, ReportSummary } from '../types/report'
import ReportResult from './ReportResult.vue'

const reports = ref<ReportSummary[]>([])
const state = ref<'loading' | 'ready' | 'error'>('loading')
const detail = ref<ReportDetail>()
const pending = ref<number>()
const failed = ref<number>()
const error = ref('')

function describeFailure(e: unknown, fallback: string) {
  if (axios.isAxiosError(e)) {
    if (e.response?.status === 403) return '当前账号无权执行此操作。'
    if (e.response?.status === 404) return '报告不可用，请刷新列表。'
  }
  return fallback
}

async function toggleDetail(id: number) {
  const closing = detail.value?.id === id
  detail.value = undefined
  failed.value = undefined
  if (closing) return
  pending.value = id
  try {
    detail.value = await getReport(id)
  } catch (e) {
    error.value = describeFailure(e, '无法读取这份报告，请刷新列表后重试。')
    failed.value = id
  } finally {
    pending.value = undefined
  }
}

async function refresh() {
  detail.value = undefined
  failed.value = undefined
  state.value = 'loading'
  try {
    reports.value = await listReports()
    state.value = 'ready'
  } catch (e) {
    error.value = describeFailure(e, '查询失败，请检查后端与数据库连接后刷新。')
    state.value = 'error'
  }
}

onMounted(refresh)
</script>

<template>
  <section aria-live="polite">
    <div class="title">
      <h2>历史报告</h2>
      <button :disabled="state === 'loading' || pending !== undefined" @click="refresh"><RefreshCw/>刷新</button>
    </div>
    <p v-if="state === 'loading'">正在查询…</p>
    <p v-else-if="state === 'error'" role="alert">{{ error }}</p>
    <p v-else-if="!reports.length" class="empty"><Inbox/>暂无历史报告</p>
    <article v-else v-for="item in reports" :key="item.id">
      <div class="row">
        <strong>#{{ item.id }}　{{ item.question }}</strong>
        <button :disabled="pending !== undefined" :aria-expanded="detail?.id === item.id" @click="toggleDetail(item.id)">
          {{ pending === item.id ? '加载中…' : detail?.id === item.id ? '收起详情' : '查看详情' }}
        </button>
      </div>
      <p>{{ item.videoName }} · {{ item.paperName }} · {{ item.analysisMode }} · {{ item.createdAt.replace('T', ' ') }}</p>
      <p v-if="failed === item.id" role="alert">{{ error }}</p>
      <ReportResult v-if="detail?.id === item.id" :preview="detail" historical />
    </article>
  </section>
</template>

<style scoped>
.row { display:flex; align-items:center; justify-content:space-between; gap:12px }
.row button { flex:none }
article + article { margin-top:16px; border-top:1px solid #e7eeee }
article > p { padding-top:4px; font-size:14px }
.preview { background:#f8fbfb; margin:14px 0 0; padding:16px }
</style>
