import axios from 'axios'
import type { ReportDetail, ReportSummary } from '../types/report'

export async function createReport(form: FormData): Promise<ReportDetail> {
  const { data } = await axios.post<ReportDetail>('/api/reports', form, { timeout: 300000 })
  return data
}

export async function getReport(id: number): Promise<ReportDetail> {
  const { data } = await axios.get<ReportDetail>(`/api/reports/${id}`, { timeout: 10000 })
  return data
}

export async function listReports(): Promise<ReportSummary[]> {
  const { data } = await axios.get<ReportSummary[]>('/api/reports', { timeout: 10000 })
  if (!Array.isArray(data)) throw new Error('历史接口未返回列表')
  return data
}
