export interface ModelCalls {
  asr: number
  llm: number
}

export interface ReportDetail extends ReportSummary {
  answer: string
  transcript: string
  prompt: string
  calls: ModelCalls
  audioSeconds: number | null
  paperText: string
}

export interface ReportSummary {
  id: number
  videoName: string
  paperName: string
  question: string
  analysisMode: 'MOCK' | 'REAL'
  createdAt: string
}
