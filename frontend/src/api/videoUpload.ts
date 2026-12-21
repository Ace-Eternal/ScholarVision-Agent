import { createSHA256, sha256 } from 'hash-wasm'
import axios from 'axios'
import { authorized } from './session'
import type { Material } from './materials'

interface Task {
  uploadId: string
  chunkSize: number
  totalChunks: number
  maxConcurrency: number
}

export async function uploadVideo(file: File, progress: (text: string) => void, signal: AbortSignal) {
  const url = '/api/videos/uploads'
  progress('正在计算视频摘要…')
  const hash = await createSHA256()
  hash.init()
  const block = 5 * 1024 ** 2
  for (let offset = 0; offset < file.size; offset += block) {
    signal.throwIfAborted()
    hash.update(new Uint8Array(await file.slice(offset, offset + block).arrayBuffer()))
  }
  signal.throwIfAborted()
  const task = await authorized<Task>({
    url, method: 'post', data: { fileName: file.name, fileSize: file.size, fileSha256: hash.digest('hex') }
  })
  const base = url + '/' + task.uploadId
  let next = 0
  let confirmed = 0
  function showProgress() {
    progress(`已确认 ${confirmed.toLocaleString()} / ${file.size.toLocaleString()} 字节（${Math.floor(confirmed * 100 / file.size)}%）`)
  }
  showProgress()
  async function worker() {
    while (next < task.totalChunks) {
      signal.throwIfAborted()
      const index = next++
      const start = index * task.chunkSize
      const data = file.slice(start, start + task.chunkSize, 'application/octet-stream')
      const digest = await sha256(new Uint8Array(await data.arrayBuffer()))
      for (let attempt = 0; ; attempt++) {
        signal.throwIfAborted()
        try {
          const receipt = await authorized<{ size: number }>({
            url: base + '/parts/' + index, method: 'put', data, timeout: 300000,
            headers: { 'Content-Type': data.type, 'X-Chunk-SHA256': digest }
          })
          confirmed += receipt.size
          showProgress()
          break
        } catch (error) {
          if (attempt >= 2 || !axios.isAxiosError(error) || axios.isCancel(error)
              || (error.response && ![429, 502, 503, 504].includes(error.response.status))) throw error
          await new Promise(resolve => setTimeout(resolve, 500 * (attempt + 1)))
        }
      }
    }
  }
  await Promise.all(Array.from({ length: task.maxConcurrency }, worker))
  signal.throwIfAborted()
  progress('分片已全部确认，正在合并和检查视频…')
  return authorized<Material>({ url: base + '/complete', method: 'post', timeout: 300000 })
}
