<script setup lang="ts">
import { ref, onMounted, onUnmounted } from 'vue'
import { uploadVideo, type Abandon } from '../api/videoUpload'
import axios from 'axios'
import { Film, FileText, Search, RefreshCw, Upload, CheckCircle2, ArrowRight } from 'lucide-vue-next'
import { getAnalysis, submitAnalysis, listMaterials, uploadMaterial, type Kind, type Material } from '../api/materials'
import { getReport } from '../api/report'
import type { ReportDetail } from '../types/report'
import ReportResult from './ReportResult.vue'
import VideoActions from './VideoActions.vue'
import { authorized } from '../api/session'

const types = {
  videos: { label: '视频', icon: Film, ext: '.mp4', limit: 50 },
  papers: { label: '论文', icon: FileText, ext: '.pdf', limit: 10 }
}
const kind = ref<Kind>('videos')
const keyword = ref('')
const items = ref<Material[]>([])
const before = ref<string | null>(null)
const selected = ref<Partial<Record<Kind, Material>>>({})
const loading = ref(false)
const uploading = ref(false)
const videoUrl = ref('')
const importing = ref(false)
const chunkedVideos = ref<boolean>()
const progress = ref('')
const abandon = ref<Abandon>()
let uploadController: AbortController | undefined
onUnmounted(() => uploadController?.abort())
const loadError = ref('')
const uploadError = ref('')
const notice = ref('')
const question = ref('')
const analyzing = ref(false)
const analysisProgress = ref('')
const analysisController = new AbortController()
onUnmounted(() => analysisController.abort())
const report = ref<ReportDetail>()
const analysisError = ref('')
let generation = 0
let applied = ''

function message(error: unknown, fallback: string) {
  return axios.isAxiosError(error) && error.response?.data?.message || fallback
}

// 每次重查建立新序号，旧搜索请求即使更晚返回也不允许覆盖当前结果。
async function load(reset = false) {
  if (reset) {
    generation++
    applied = keyword.value.trim()
    items.value = []
    before.value = null
  } else if (loading.value) return
  const current = generation
  loading.value = true
  loadError.value = ''
  try {
    const page = await listMaterials(kind.value, applied, before.value)
    if (current !== generation) return
    chunkedVideos.value = page.chunkedVideos
    items.value.push(...page.items)
    before.value = page.hasMore ? page.nextBefore : null
  } catch (e) {
    if (current === generation) loadError.value = message(e, '加载资料失败，请稍后重试。')
  } finally {
    if (current === generation) loading.value = false
  }
}

function switchKind(next: Kind) {
  if (next === kind.value) return
  kind.value = next
  keyword.value = notice.value = uploadError.value = ''
  void load(true)
}

function choose(item: Material) {
  selected.value[kind.value] = selected.value[kind.value]?.id === item.id ? undefined : item
  report.value = undefined
  analysisError.value = ''
}

async function removeVideo(item: Material) {
  if (!window.confirm('确认删除视频「' + item.fileName + '」？删除后无法播放、导出音频或再次分析。已有报告将保留。')) return
  uploadError.value = notice.value = ''
  try {
    const { cleaned } = await authorized<{ cleaned: boolean }>({
      method: 'delete', url: '/api/videos/' + item.id, timeout: 90000
    })
    if (selected.value.videos?.id === item.id) selected.value.videos = undefined
    notice.value = cleaned ? '视频已删除。' : '视频已从资料库删除，存储文件尚未清理完成。'
    if (kind.value === 'videos') await load(true)
  } catch (e) {
    uploadError.value = message(e, '删除结果未知，请刷新资料确认。')
  }
}

function reuse(item: Material) {
  selected.value.videos = item
  report.value = undefined
  analysisError.value = ''
  if (!selected.value.papers) switchKind('papers')
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

async function abandonUpload() {
  const action = abandon.value
  if (!action) return
  abandon.value = undefined
  uploadController?.abort()
  progress.value = '正在放弃上传…'
  try {
    await action()
    notice.value = '已放弃上传。'
  } catch (e) {
    uploadError.value = message(e, '无法确认放弃结果，请重新选择文件核对进度。')
  } finally {
    progress.value = ''
    uploading.value = false
  }
}

async function importVideo() {
  if (uploading.value || !videoUrl.value.trim()) return
  uploading.value = importing.value = true
  notice.value = uploadError.value = ''
  try {
    const saved = await authorized<Material>({
      url: '/api/videos/import', method: 'post', data: { url: videoUrl.value.trim() }, timeout: 300000
    })
    videoUrl.value = keyword.value = ''
    notice.value = '已保存「' + saved.fileName + '」。同一内容只保留一份。'
    await load(true)
  } catch (e) {
    uploadError.value = message(e, '未收到导入结果，请先刷新资料确认。')
  } finally {
    uploading.value = importing.value = false
  }
}

async function upload(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file || uploading.value) return
  const { ext } = types[kind.value]
  const chunked = kind.value === 'videos' && chunkedVideos.value
  const limit = chunked ? 2048 : types[kind.value].limit
  notice.value = uploadError.value = ''
  if (!file.name.toLowerCase().endsWith(ext) || !file.size || file.size > limit * 1024 ** 2) {
    uploadError.value = '请选择非空的 ' + ext + ' 文件，最大 ' + limit + ' MiB。'
    return
  }
  uploading.value = true
  const controller = new AbortController()
  uploadController = controller
  try {
    const saved = chunked && file.size > 5 * 1024 ** 2
      ? await uploadVideo(file, text => { progress.value = text }, controller.signal,
          action => { abandon.value = action })
      : await uploadMaterial(kind.value, file)
    notice.value = '已保存「' + saved.fileName + '」，刷新资料后可查看。同一内容只保留一份。'
  } catch (e) {
    if (!controller.signal.aborted) uploadError.value = message(e, '上传失败，请检查文件后重试。')
  } finally {
    if (!controller.signal.aborted) {
      controller.abort()
      abandon.value = undefined
      progress.value = ''
      uploading.value = false
    }
  }
}

async function submit() {
  const { videos, papers } = selected.value
  if (analyzing.value || !videos || !papers || !question.value.trim()) return
  analyzing.value = true
  analysisError.value = ''
  report.value = undefined
  let acceptedId: string | undefined
  try {
    const { signal } = analysisController
    analysisProgress.value = '正在提交…'
    const { taskId } = await submitAnalysis(videos.id, papers.id, question.value.trim(), signal)
    acceptedId = taskId
    analysisProgress.value = '任务 #' + taskId + ' 已受理'
    // 上一次查询完成后再等待，避免慢响应导致状态倒退。
    while (!signal.aborted) {
      const task = await getAnalysis(taskId, signal)
      if (task.status === 'SUCCEEDED' && task.reportId) {
        report.value = await getReport(task.reportId, signal)
        return
      }
      if (task.status !== 'QUEUED' && task.status !== 'RUNNING') {
        analysisError.value = task.errorMessage || (task.status === 'REJECTED' ? '系统繁忙，请稍后重试。' : '未获得分析报告。')
        return
      }
      analysisProgress.value = '任务 #' + taskId + (task.status === 'QUEUED' ? ' 排队中' : ' 分析中')
      await new Promise(resolve => window.setTimeout(resolve, 2000))
    }
  } catch (e) {
    analysisError.value = message(e, acceptedId
      ? '任务 #' + acceptedId + ' 无法获取最新结果，请稍后查看历史报告。' : '无法确认提交结果，请稍后查看历史报告。')
  } finally {
    analysisProgress.value = ''
    analyzing.value = false
  }
}

function formatSize(bytes: number) {
  return bytes < 1048576 ? Math.ceil(bytes / 1024) + ' KiB' : (bytes / 1048576).toFixed(1) + ' MiB'
}

onMounted(() => load(true))
</script>

<template>
  <form v-if="selected.videos || selected.papers" @submit.prevent="submit">
    <div class="title">
      <h2>已选资料</h2>
      <button type="button" :disabled="analyzing" @click="selected = {}; report = undefined; analysisError = ''">清空选择</button>
    </div>
    <div class="choices">
      <button v-for="(type, key) in types" :key="key" type="button" :disabled="uploading" @click="switchKind(key)">
        <component :is="type.icon" />
        <strong :title="selected[key]?.fileName">{{ selected[key]?.fileName || '选择' + type.label }}</strong>
        <small v-if="selected[key]">#{{ selected[key]?.id }}</small>
      </button>
    </div>
    <template v-if="selected.videos && selected.papers">
      <label for="reuse-question">分析问题</label>
      <textarea id="reuse-question" v-model="question" required maxlength="500" :disabled="analyzing"
                placeholder="例如，演讲和论文给出的结论一致吗？" @input="report = undefined; analysisError = ''" />
      <p v-if="analysisProgress" role="status">{{ analysisProgress }}</p>
      <p v-if="analysisError" role="alert">{{ analysisError }}</p>
      <footer>本地模拟分析，报告保存至历史记录。
        <button :disabled="analyzing || !question.trim()">{{ analyzing ? '请稍候…' : '使用已选资料分析' }}<ArrowRight /></button>
      </footer>
    </template>
  </form>
  <ReportResult v-if="report" :preview="report" />
  <section aria-label="资料库">
    <div class="title">
      <div class="tabs">
        <button v-for="(type, key) in types" :key="key" :disabled="uploading"
                :aria-pressed="kind === key" @click="switchKind(key)">
          <component :is="type.icon" />{{ type.label }}
        </button>
      </div>
      <label class="upload">
        <Upload :size="16" />{{ uploading && !importing ? '上传中…' : '上传' + types[kind].label }}
        <input type="file" :accept="types[kind].ext" :disabled="uploading || chunkedVideos === undefined" @change="upload">
      </label>
    </div>
    <form v-if="kind === 'videos'" class="link-import" @submit.prevent="importVideo">
      <input v-model="videoUrl" type="url" required maxlength="4096" autocomplete="off"
             aria-label="授权视频链接" placeholder="粘贴授权 MP4 直链（最多 50 MiB、5 分钟）" :disabled="uploading">
      <button :disabled="uploading || !videoUrl.trim()">{{ importing ? '正在导入…' : '导入视频' }}</button>
    </form>
    <div class="tools">
      <form role="search" @submit.prevent="load(true)">
        <input v-model="keyword" type="search" maxlength="255" aria-label="按文件名搜索" placeholder="按文件名搜索"
               @search="!keyword && load(true)">
        <button><Search />搜索</button>
      </form>
      <button @click="notice = ''; load(true)"><RefreshCw />刷新资料</button>
    </div>
    <p v-if="notice" role="status">{{ notice }}</p>
    <p v-if="progress" role="status">{{ progress }}</p>
    <button v-if="abandon" @click="abandonUpload">放弃上传</button>
    <p v-if="uploadError" role="alert">{{ uploadError }}</p>
    <div v-if="items.length" class="cards">
      <article v-for="item in items" :key="kind + item.id">
      <button :data-id="item.id" :disabled="analyzing"
              :aria-pressed="selected[kind]?.id === item.id" @click="choose(item)">
        <span class="line">
          <component :is="types[kind].icon" /><small>#{{ item.id }}</small>
          <CheckCircle2 v-if="selected[kind]?.id === item.id" />
        </span>
        <strong :title="item.fileName">{{ item.fileName }}</strong>
        <small>{{ formatSize(item.sizeBytes) }} · {{ item.createdAt.replace('T', ' ').slice(0, 16) }}</small>
      </button>
      <VideoActions v-if="kind === 'videos'" :item="item" :disabled="analyzing || uploading"
                    @remove="removeVideo(item)" @reuse="reuse(item)" />
      </article>
    </div>
    <p v-if="loadError" role="alert">{{ loadError }}<button @click="load()">重试</button></p>
    <div v-else class="empty" role="status">
      <span v-if="loading">正在加载…</span>
      <button v-else-if="before" @click="load()">加载更多</button>
      <span v-else-if="items.length">已显示全部 {{ items.length }} 份{{ types[kind].label }}</span>
      <span v-else>{{ applied ? '没有匹配的资料' : '暂无' + types[kind].label + '，可单独上传文件。' }}</span>
    </div>
  </section>
</template>

<style scoped>
.tabs,.tools,.line,.upload,form[role=search] { display:flex; align-items:center; gap:10px }
.tabs button { color:#607682; font-size:16px; padding:7px 12px; border-radius:9px }
.tabs button[aria-pressed=true] { background:#e7f5f1; color:#08796f; font-weight:600 }
.upload { position:relative; cursor:pointer; padding:8px 13px; font-size:14px; border-radius:9px }
.upload,footer button:enabled { background:#08796f; color:white }
.upload:focus-within { outline:2px solid #153445; outline-offset:2px }
.tools { margin-top:16px }
.link-import { display:flex; align-items:center; gap:10px; padding:6px 10px; margin:16px 0 0; border-radius:10px; box-shadow:none }
.link-import input { min-width:0; flex:1; font:inherit; border:none; color:inherit }
.link-import button { flex:none; background:#08796f; color:white; border-radius:8px; padding:8px 12px }
form[role=search] { box-shadow:none; flex:1; padding:3px 10px; margin:0; min-width:0; border-radius:10px }
input[type=search] { min-width:0; flex:1; font:inherit; border:none; color:inherit }
button svg,form[role=search] button { flex:none }
.cards,.choices { display:grid; gap:12px; margin-top:16px; grid-template-columns:repeat(auto-fill,minmax(min(244px,100%),1fr)) }
.cards button,.choices button { padding:15px; border:1px solid #dbe6e5; border-radius:12px; min-width:0; text-align:left }
.cards article { min-width:0 }
.cards button { display:block; width:100% }
.cards button:hover,.choices button:hover,.cards button[aria-pressed=true] { background:#f1faf7; border-color:#289889; text-decoration:none }
.cards strong { margin:8px 0 2px }
.line small { margin-right:auto }
small,.empty { color:#607682; font-size:13px }
.empty button { background:#e7f5f1; padding:8px 24px; border-radius:10px }
.choices { margin-bottom:12px; grid-template-columns:repeat(2,minmax(0,1fr)) }
.choices strong { font-size:14px }
textarea { margin:8px 0 14px }
@media(max-width:560px) {
  .choices { grid-template-columns:1fr }
  .tabs,.tools { gap:4px }
  .tabs button,.upload { padding:6px 8px; gap:4px }
}
</style>
