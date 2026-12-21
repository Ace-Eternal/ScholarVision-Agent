import { createSHA256, sha256 } from 'hash-wasm'
import axios from 'axios'
import { authorized, userId } from './session'
import type { Material } from './materials'

interface Task {
  uploadId: string
  chunkSize: number
  totalChunks: number
  maxConcurrency: number
  status: 'UPLOADING' | 'MERGING' | 'COMPLETED'
  fileSize: number
  fileSha256: string
  uploadedParts: number[]
}

const url = '/api/videos/uploads'

async function retry<T>(signal: AbortSignal, send: () => Promise<T>) {
  for (let attempt = 0; ; attempt++) {
    signal.throwIfAborted()
    try {
      return await send()
    } catch (error) {
      if (attempt >= 2 || !axios.isAxiosError(error) || axios.isCancel(error)
          || (error.response && ![429, 502, 503, 504].includes(error.response.status)
            && error.response.data?.code !== 'UPLOAD_MERGING')) throw error
      await new Promise(resolve => setTimeout(resolve, 500 * (attempt + 1)))
    }
  }
}

async function findTask(key: string, file: File, fileSha256: string, signal: AbortSignal) {
  const id = localStorage.getItem(key)
  if (id && /^[a-f0-9-]{36}$/.test(id)) {
    try {
      const task = await authorized<Task>({ url: url + '/' + id, timeout: 300000 }, signal)
      if (task.fileSize === file.size && task.fileSha256 === fileSha256) return task
    } catch (error) {
      if (!axios.isAxiosError(error) || !error.response || ![404, 410].includes(error.response.status)) throw error
    }
  }
  signal.throwIfAborted()
  return authorized<Task>({
    url, method: 'post', timeout: 300000, data: { fileName: file.name, fileSize: file.size, fileSha256 }
  }, signal)
}

export type Abandon = () => Promise<void>

export async function uploadVideo(file: File, progress: (text: string) => void, signal: AbortSignal,
                                  allowAbandon: (action?: Abandon) => void) {
  progress('正在计算视频摘要…')
  const hash = await createSHA256()
  hash.init()
  const block = 5 * 1024 ** 2
  for (let offset = 0; offset < file.size; offset += block) {
    signal.throwIfAborted()
    hash.update(new Uint8Array(await file.slice(offset, offset + block).arrayBuffer()))
  }
  signal.throwIfAborted()
  const digest = hash.digest('hex')
  const key = `sv:upload:${location.origin}:${import.meta.env.SV_API_PORT}:${userId.value}:${digest}`
  progress('正在核对已上传的分片…')
  const task = await findTask(key, file, digest, signal)
  signal.throwIfAborted()
  const base = url + '/' + task.uploadId
  localStorage.setItem(key, task.uploadId)
  function forget() {
    if (localStorage.getItem(key) === task.uploadId) localStorage.removeItem(key)
  }
  async function complete() {
    const saved = await retry(signal, () => authorized<Material>({
      url: base + '/complete', method: 'post', timeout: 300000
    }, signal))
    forget()
    return saved
  }
  if (task.status !== 'UPLOADING') return complete()
  allowAbandon(async () => {
    await authorized({ url: base, method: 'delete', timeout: 90000 })
    forget()
  })
  const uploaded = new Set(task.uploadedParts)
  let next = 0
  let confirmed = 0
  for (const index of uploaded) confirmed += Math.min(task.chunkSize, file.size - index * task.chunkSize)
  function showProgress() {
    progress(`已确认 ${confirmed.toLocaleString()} / ${file.size.toLocaleString()} 字节（${Math.floor(confirmed * 100 / file.size)}%）`)
  }
  showProgress()
  async function worker() {
    while (next < task.totalChunks) {
      signal.throwIfAborted()
      const index = next++
      if (uploaded.has(index)) continue
      const start = index * task.chunkSize
      const data = file.slice(start, start + task.chunkSize, 'application/octet-stream')
      const digest = await sha256(new Uint8Array(await data.arrayBuffer()))
      const receipt = await retry(signal, () => authorized<{ size: number }>({
        url: base + '/parts/' + index, method: 'put', data, timeout: 300000,
        headers: { 'Content-Type': data.type, 'X-Chunk-SHA256': digest }
      }, signal))
      confirmed += receipt.size
      showProgress()
    }
  }
  await Promise.all(Array.from({ length: task.maxConcurrency }, worker))
  signal.throwIfAborted()
  allowAbandon()
  progress('分片已全部确认，正在合并和检查视频…')
  return complete()
}
