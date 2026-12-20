export interface ModelCalls {
  asr: number
  llm: number
}

export interface MaterialPreview {
  analysisMode: 'MOCK'
  answer: string
  transcript: string
  prompt: string
  calls: ModelCalls
  videoName: string
  paperName: string
  question: string
  videoPath: string
  audioPath: string
  paperPath: string
  audioSeconds: number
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
