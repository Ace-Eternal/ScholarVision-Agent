import { authorized } from './session'

export type Kind = 'videos' | 'papers'
export interface Material {
  id: string
  fileName: string
  sizeBytes: number
  createdAt: string
  hasCover: boolean
  durationMs: number | null
  hasAudio: boolean | null
}

export function mediaTicket(id: string, purpose: 'stream' | 'audio') {
  return authorized<{ url: string; expiresIn: number }>({
    url: '/api/videos/' + id + '/tickets', method: 'post', params: { purpose }
  })
}
interface MaterialPage {
  chunkedVideos: boolean
  items: Material[]
  hasMore: boolean
  nextBefore: string | null
}

export function listMaterials(kind: Kind, q: string, before: string | null) {
  return authorized<MaterialPage>({
    url: '/api/' + kind, params: { limit: 24, q: q || undefined, before }
  })
}

export function uploadMaterial(kind: Kind, file: File) {
  const data = new FormData()
  data.append('file', file)
  return authorized<Material>({ url: '/api/' + kind, method: 'post', data, timeout: 300000 })
}

export function submitAnalysis(videoId: string, paperId: string, question: string, signal: AbortSignal) {
  return authorized<{ taskId: string }>({
    url: '/api/analysis-tasks', method: 'post',
    data: { videoId, paperId, question }
  }, signal)
}

interface AnalysisTask {
  taskId: string
  status: 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'REJECTED'
  reportId?: string
  errorMessage?: string
}

export function getAnalysis(taskId: string, signal: AbortSignal) {
  return authorized<AnalysisTask>({ url: '/api/analysis-tasks/' + taskId }, signal)
}
