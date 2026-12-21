import { authorized } from './session'
import type { ReportDetail, ReportSummary } from '../types/report'

export async function createReport(form: FormData): Promise<ReportDetail> {
  return authorized<ReportDetail>({ method: 'post', url: '/api/reports', data: form, timeout: 300000 })
}

export async function getReport(id: number | string, signal?: AbortSignal): Promise<ReportDetail> {
  return authorized<ReportDetail>({ url: `/api/reports/${id}` }, signal)
}

export async function listReports(): Promise<ReportSummary[]> {
  const data = await authorized<ReportSummary[]>({ url: '/api/reports' })
  if (!Array.isArray(data)) throw new Error('历史接口未返回列表')
  return data
}
