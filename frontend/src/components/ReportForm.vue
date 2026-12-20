<script setup lang="ts">
import { ref } from 'vue'
import axios from 'axios'
import { createReport } from '../api/report'
import type { ReportDetail, ModelCalls } from '../types/report'
import ReportResult from './ReportResult.vue'
import { FileText, Film, Upload, ArrowRight, RotateCcw } from 'lucide-vue-next'

const fields = [
  { key: 'video', label: '演讲视频', ext: 'mp4', limit: 50, icon: Film },
  { key: 'paper', label: '文字型论文', ext: 'pdf', limit: 10, icon: FileText }
]
const labels = ref<Record<string, string>>({})
const question = ref('')
const busy = ref(false)
const emit = defineEmits<{ created: [id: number] }>()
const preview = ref<ReportDetail>()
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
    preview.value = await createReport(data)
    emit('created', preview.value.id)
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
    <footer><span>仅支持样本视频 report.mp4。模拟报告将保存在本机，不调用外部模型。</span>
      <button :disabled="busy">{{ busy ? '正在模拟分析…' : '开始模拟分析' }} <ArrowRight/></button>
    </footer>
  </form>
  <ReportResult v-if="preview" :preview="preview" />
</template>

<style scoped>
footer button:enabled { background:#08796f; color:white }
[role=alert] { margin-bottom:12px }
</style>
