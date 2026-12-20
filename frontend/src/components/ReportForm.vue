<script setup lang="ts">
import { ref } from 'vue'
import { FileText, Film, Upload, ArrowRight, RotateCcw } from 'lucide-vue-next'

const fields = [
  { key: 'video', label: '演讲视频', ext: 'mp4', limit: 50, icon: Film },
  { key: 'paper', label: '文字型论文', ext: 'pdf', limit: 10, icon: FileText }
]
const labels = ref<Record<string, string>>({})
const question = ref('')

function selectFile(event: Event, field: typeof fields[number]) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  if (!file.name.toLowerCase().endsWith('.' + field.ext) || !file.size || file.size > field.limit * 1024 ** 2) {
    input.value = ''
    labels.value[field.key] = '请检查格式及文件大小'
    return
  }
  labels.value[field.key] = file.name
}

function reset() {
  labels.value = {}
  question.value = ''
}
</script>

<template>
  <form @reset="reset" @submit.prevent>
    <div class="title"><h2>新建分析</h2><button type="reset"><RotateCcw/>重置</button></div>
    <div class="files">
      <label v-for="field in fields" :key="field.key" :class="field.key">
        <input type="file" :name="field.key" :accept="'.' + field.ext" :aria-label="field.label"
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
      <textarea v-model="question" id="question" maxlength="500" placeholder="例如，演讲与论文中的实验结果是否一致？"></textarea>
      <small>{{ question.length }} / 500</small>
    </div>
    <footer><span>当前仅可选择文件和查询历史，分析功能尚未开放。</span>
      <button disabled>开始分析 <ArrowRight/></button>
    </footer>
  </form>
</template>
