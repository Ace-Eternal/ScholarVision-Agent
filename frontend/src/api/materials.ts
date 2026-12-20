import { authorized } from './session'
import type { ReportDetail } from '../types/report'

export type Kind = 'videos' | 'papers'
export interface Material {
  id: string
  fileName: string
  sizeBytes: number
  createdAt: string
}
interface MaterialPage {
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

export function analyze(videoId: string, paperId: string, question: string) {
  return authorized<ReportDetail>({
    url: '/api/reports/from-materials', method: 'post', timeout: 300000,
    data: { videoId, paperId, question }
  })
}
