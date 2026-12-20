<script setup lang="ts">
import type { ReportDetail } from '../types/report'
defineProps<{ preview: ReportDetail; historical?: boolean }>()
</script>

<template>
  <section aria-live="polite" class="preview">
    <div class="title"><h2>{{ historical ? '历史报告' : '已保存报告' }} #{{ preview.id }}</h2><small>{{ preview.analysisMode === 'MOCK' ? '模拟 · MOCK' : 'REAL' }}</small></div>
    <p>{{ preview.createdAt.replace('T', ' ') }} · {{ preview.videoName }}</p>
    <p><strong>{{ preview.question }}</strong></p>
    <p>{{ preview.answer }}</p>
    <p class="counts">本次调用 · ASR {{ preview.calls.asr }} 次　LLM {{ preview.calls.llm }} 次</p>
    <p><span v-if="preview.audioSeconds != null">音频 {{ preview.audioSeconds.toFixed(2) }} 秒 · WAV / 16 kHz / 单声道 · </span>论文 {{ preview.paperText.length }} 字符</p>
    <details>
      <summary>{{ preview.analysisMode === 'MOCK' ? '模拟转写 · 样本预置稿' : '演讲转写' }}</summary>
      <pre>{{ preview.transcript }}</pre>
    </details>
    <details>
      <summary>论文全文 · {{ preview.paperName }}</summary>
      <pre>{{ preview.paperText }}</pre>
    </details>
    <details>
      <summary>{{ historical ? '查看按当前模板重建的提示词' : '查看发送给本地模拟 LLM 的提示词' }}</summary>
      <pre>{{ preview.prompt }}</pre>
    </details>
    <details>
      <summary>本地文件位置（相对于存储根目录）</summary>
      <div v-for="path in [preview.videoPath, preview.paperPath, preview.audioPath]" :key="path">{{ path }}</div>
    </details>
  </section>
</template>

<style scoped>
.counts { color:#08796f; font-weight:600 }
.preview strong { white-space:normal; overflow-wrap:anywhere }
details { margin-top:16px; overflow-wrap:anywhere }
summary { cursor:pointer; color:#08796f; font-weight:600 }
pre { max-height:350px; overflow:auto; background:#f5f8f8; padding:16px; white-space:pre-wrap; font:inherit; line-height:1.9 }
</style>
