export interface ReportSummary {
  id: number
  videoName: string
  paperName: string
  question: string
  analysisMode: 'MOCK' | 'REAL'
  createdAt: string
}
