import axios from 'axios'
import type { ReportSummary } from '../types/report'

export async function listReports(): Promise<ReportSummary[]> {
  const { data } = await axios.get<ReportSummary[]>('/api/reports', { timeout: 10000 })
  if (!Array.isArray(data)) throw new Error('历史接口未返回列表')
  return data
}
