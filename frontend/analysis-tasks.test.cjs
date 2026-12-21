const { chromium } = require('playwright')
const assert = require('node:assert/strict')
const { test } = require('node:test')

// 完全拦截 API，单独验证网页的状态流转与轮询生命周期。
test('资料库异步分析：受理、轮询、报告、失败、繁忙及离开页面', async t => {
  const { createServer } = await import('vite')
  const server = await createServer({ server: { port: 19782 } })
  t.after(() => server.close())
  await server.listen()
  const browser = await chromium.launch({ executablePath: process.env.CHROMIUM_PATH })
  t.after(() => browser.close())
  const page = await browser.newPage()
  page.setDefaultTimeout(6000)
  let submitted = 0
  let polls = 0
  let reads = 0
  const stages = ['QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'RUNNING']
  await page.route(url => url.pathname.startsWith('/api/'), route => {
    const path = new URL(route.request().url()).pathname
    const ok = json => route.fulfill({ json })
    if (path === '/api/user/login') return ok({ user: { id: 1, username: 'testuser' }, token: 'mock', expiresIn: 300 })
    if (path === '/api/videos' || path === '/api/papers') {
      const video = path === '/api/videos'
      return ok({ items: [{ id: video ? '1' : '2', fileName: video ? 'a.mp4' : 'b.pdf', sizeBytes: 20, createdAt: '2026-01-01' }] })
    }
    if (path === '/api/analysis-tasks') {
      assert.deepEqual(route.request().postDataJSON(), { videoId: '1', paperId: '2', question: '问题' })
      if (++submitted === 3) return route.fulfill({ status: 503, json: { code: 'ANALYSIS_BUSY', message: '系统繁忙' } })
      return route.fulfill({ status: 202, json: { taskId: String(submitted) } })
    }
    if (path === '/api/analysis-tasks/' + submitted) {
      return ok({ taskId: String(submitted), status: stages[polls++], reportId: '8', errorMessage: '模拟失败' })
    }
    if (path === '/api/reports/8') {
      reads++
      return ok({ id: 8, createdAt: '2026-01-01', answer: '测试报告', calls: {}, paperText: '' })
    }
    return ok([])
  })
  await page.goto(server.resolvedUrls.local[0])
  await page.fill('#username', 'testuser')
  await page.fill('#password', 'Testing123!')
  await page.click('button[type=submit]')
  await page.click('[data-id="1"]')
  await page.locator('.tabs button').filter({ hasText: '论文' }).click()
  await page.click('[data-id="2"]')
  await page.fill('#reuse-question', '问题')
  const submit = () => page.getByText('使用已选资料分析').click()
  await submit()
  await page.getByText('任务 #1 排队中').waitFor()
  await page.getByText('任务 #1 分析中').waitFor()
  await page.getByText('测试报告').waitFor()
  await page.waitForTimeout(2200)
  assert.deepEqual([polls, reads], [3, 1])
  await submit()
  await page.getByText('模拟失败').waitFor()
  await submit()
  await page.getByText('系统繁忙').waitFor()
  await submit()
  await page.getByText('任务 #4 分析中').waitFor()
  await page.getByText('上传分析与历史').click()
  await page.waitForTimeout(2200)
  assert.deepEqual([submitted, polls, reads], [4, 5, 1])
})
