<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import axios from 'axios'
import { Film, Play } from 'lucide-vue-next'
import { mediaTicket, type Material } from '../api/materials'
import { authorized } from '../api/session'

const props = defineProps<{ item: Material; disabled: boolean }>()
defineEmits<{ remove: []; reuse: [] }>()
const base = '/api/videos/' + props.item.id
const cover = ref('')
const player = ref<HTMLVideoElement>()
const playing = ref(false)
const downloading = ref(false)
const error = ref('')
let disposed = false
let expires = 0
let position = 0
let download: AbortController | undefined

function failure(e: unknown, message: string) {
  error.value = axios.isAxiosError(e) && e.response?.data?.message || message
}

onMounted(async () => {
  if (!props.item.hasCover) return
  try {
    const blob = await authorized<Blob>({ url: base + '/cover', responseType: 'blob' })
    if (!disposed) cover.value = URL.createObjectURL(blob)
  } catch {
    error.value = '封面暂不可用'
  }
})

onUnmounted(() => {
  disposed = true
  download?.abort()
  if (cover.value) URL.revokeObjectURL(cover.value)
})

async function play() {
  error.value = ''
  try {
    const ticket = await mediaTicket(props.item.id, 'stream')
    if (!player.value) return
    expires = Date.now() + ticket.expiresIn * 1000 - 5000
    playing.value = true
    player.value.src = ticket.url
    player.value.currentTime = position
    await player.value.play()
  } catch (e) {
    failure(e, '播放失败，请检查视频格式或重新播放。')
  }
}

function playbackError() {
  if (Date.now() >= expires && expires) void play()
  else {
    playing.value = false
    error.value = '视频暂时无法播放，请刷新资料。'
  }
}

async function exportAudio() {
  if (downloading.value) {
    download?.abort()
    return
  }
  error.value = ''
  downloading.value = true
  download = new AbortController()
  const { signal } = download
  try {
    const ticket = await mediaTicket(props.item.id, 'audio')
    const response = await fetch(ticket.url, { signal, referrerPolicy: 'no-referrer' })
    if (!response.ok) {
      error.value = (await response.json()).message || '音频导出失败'
      return
    }
    const link = document.createElement('a')
    link.href = URL.createObjectURL(await response.blob())
    link.download = props.item.fileName.slice(0, -4) + '.mp3'
    link.click()
    window.setTimeout(() => URL.revokeObjectURL(link.href), 60000)
  } catch (e) {
    if (!signal.aborted) failure(e, '音频导出失败，请稍后重试。')
  } finally {
    downloading.value = false
  }
}
</script>

<template>
  <div class="media">
    <button v-if="!playing" class="preview" :aria-label="'播放 ' + item.fileName" @click="play">
      <img v-if="cover" :src="cover" alt="">
      <Film v-else :size="42" />
      <span><Play :size="15" />播放</span>
    </button>
    <video v-show="playing" ref="player" controls playsinline preload="none"
           @play="expires && Date.now() >= expires && play()"
           @timeupdate="position = player?.currentTime || 0" @error="playbackError" />
    <div class="actions">
      <button :disabled="disabled || item.hasAudio === false" @click="$emit('reuse')">再次分析</button>
      <button v-if="item.hasAudio !== false" @click="exportAudio">{{ downloading ? '取消下载' : '导出 MP3' }}</button>
      <small v-else>无音轨</small>
      <button class="remove" :disabled="disabled" @click="$emit('remove')">删除</button>
    </div>
    <p v-if="error" role="alert">{{ error }}</p>
  </div>
</template>

<style scoped>
.media { margin-top:8px }
.preview,video { width:100%; aspect-ratio:16/9; border-radius:10px; background:#162f3a }
.preview { display:grid; place-items:center; position:relative; overflow:hidden; color:#9cb5bb; padding:0 }
img { width:100%; height:100%; object-fit:contain; position:absolute }
.preview span { display:flex; align-items:center; gap:5px; position:absolute; bottom:9px; left:9px;
  background:#10262ecd; color:white; border-radius:6px; padding:5px 9px; font-size:13px }
.actions { display:flex; align-items:center; gap:12px; padding:9px 3px; font-size:14px }
.actions button { font-size:inherit }
.remove { color:#a33737; margin-left:auto }
</style>
