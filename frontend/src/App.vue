<script setup lang="ts">
import { ref } from 'vue'
import { BookOpen, Activity } from 'lucide-vue-next'
import ReportForm from './components/ReportForm.vue'
import ReportHistory from './components/ReportHistory.vue'

const latestReportId = ref<number>()
</script>

<template>
  <header><nav><span class="logo"><BookOpen /></span>ScholarVision <small>V0.1</small>
    <span class="mode"><Activity :size="16"/> 本地模拟模式</span>
  </nav></header>
  <main>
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
