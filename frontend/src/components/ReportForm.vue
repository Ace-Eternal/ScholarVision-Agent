<script setup lang="ts">
import { ref } from 'vue'
import axios from 'axios'
import { prepareMaterials } from '../api/report'
import type { MaterialPreview, ModelCalls } from '../types/report'
import { FileText, Film, Upload, ArrowRight, RotateCcw } from 'lucide-vue-next'

const fields = [
  { key: 'video', label: '演讲视频', ext: 'mp4', limit: 50, icon: Film },
  { key: 'paper', label: '文字型论文', ext: 'pdf', limit: 10, icon: FileText }
]
const labels = ref<Record<string, string>>({})
const question = ref('')
const busy = ref(false)
const preview = ref<MaterialPreview>()
const error = ref('')
const failedCalls = ref<ModelCalls>()

function clearResult() {
  failedCalls.value = undefined
  preview.value = undefined
  error.value = ''
}

async function submit(event: Event) {
  if (busy.value) return
  clearResult()
  const data = new FormData(event.currentTarget as HTMLFormElement)
  if (!question.value.trim()) {
    error.value = '请输入分析问题'
    return
  }
  busy.value = true
  try {
    preview.value = await prepareMaterials(data)
  } catch (e) {
    const failure = axios.isAxiosError(e) ? e.response?.data : undefined
    failedCalls.value = failure?.calls
    error.value = failure?.message || '模拟分析失败，请检查材料与后端连接后重试。'
  } finally {
    busy.value = false
  }
}

function selectFile(event: Event, field: typeof fields[number]) {
  clearResult()
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) {
    delete labels.value[field.key]
    return
  }
  if (!file.name.toLowerCase().endsWith('.' + field.ext) || !file.size || file.size > field.limit * 1024 ** 2) {
    input.value = ''
    labels.value[field.key] = '请检查格式及文件大小'
    return
  }
  labels.value[field.key] = file.name
}

function reset() {
  clearResult()
  labels.value = {}
  question.value = ''
}
</script>

<template>
  <form @reset="reset" @submit.prevent="submit">
    <div class="title"><h2>新建分析</h2><button type="reset" :disabled="busy"><RotateCcw/>重置</button></div>
    <div class="files">
      <label v-for="field in fields" :key="field.key" :class="field.key">
        <input type="file" required :disabled="busy" :name="field.key" :accept="'.' + field.ext" :aria-label="field.label"
               @change="selectFile($event, field)">
        <span class="tile"><component :is="field.icon"/></span>
        <span class="file-info"><strong>{{ labels[field.key] || field.label }}</strong>
          {{ field.ext.toUpperCase() }} · 最大 {{ field.limit }} MiB
        </span>
        <Upload :size="19"/>
      </label>
    </div>
    <label for="question">分析问题</label>
    <div class="question">
      <textarea v-model="question" id="question" name="question" required :disabled="busy" @input="clearResult"
                maxlength="500" placeholder="例如，演讲与论文中的实验结果是否一致？"></textarea>
      <small>{{ question.length }} / 500</small>
    </div>
    <p v-if="error" role="alert">{{ error }}
      <span v-if="failedCalls">（ASR {{ failedCalls.asr }} 次，LLM {{ failedCalls.llm }} 次）</span>
    </p>
    <footer><span>本地模拟仅支持样本视频 report.mp4。不会调用外部模型或写入历史。</span>
      <button :disabled="busy">{{ busy ? '正在模拟分析…' : '开始模拟分析' }} <ArrowRight/></button>
    </footer>
  </form>
  <section v-if="preview" aria-live="polite" class="preview">
    <div class="title"><h2>模拟分析结果</h2><small>{{ preview.analysisMode }}</small></div>
    <p><strong>{{ preview.question }}</strong></p>
    <p>{{ preview.answer }}</p>
    <p class="counts">本次调用 · ASR {{ preview.calls.asr }} 次　LLM {{ preview.calls.llm }} 次</p>
    <p>音频 {{ preview.audioSeconds.toFixed(2) }} 秒 · WAV / 16 kHz / 单声道 · 论文 {{ preview.paperText.length }} 字符</p>
    <details>
      <summary>模拟转写 · 样本预置稿</summary>
      <pre>{{ preview.transcript }}</pre>
    </details>
    <details>
      <summary>论文全文 · {{ preview.paperName }}</summary>
      <pre>{{ preview.paperText }}</pre>
    </details>
    <details>
      <summary>查看发送给本地模拟 LLM 的提示词</summary>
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
footer button:enabled { background:#08796f; color:white }
[role=alert] { margin-bottom:12px }
details { margin-top:16px; overflow-wrap:anywhere }
summary { cursor:pointer; color:#08796f; font-weight:600 }
pre { max-height:350px; overflow:auto; background:#f5f8f8; padding:16px; white-space:pre-wrap; font:inherit; line-height:1.9 }
</style>
