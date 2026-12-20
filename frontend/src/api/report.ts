import axios from 'axios'
import type { MaterialPreview, ReportSummary } from '../types/report'

export async function prepareMaterials(form: FormData): Promise<MaterialPreview> {
  const { data } = await axios.post<MaterialPreview>('/api/reports', form, { timeout: 300000 })
  return data
}

export async function listReports(): Promise<ReportSummary[]> {
  const { data } = await axios.get<ReportSummary[]>('/api/reports', { timeout: 10000 })
  if (!Array.isArray(data)) throw new Error('历史接口未返回列表')
  return data
}
