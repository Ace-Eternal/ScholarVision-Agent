const { chromium } = require('playwright')
const assert = require('node:assert/strict')
async function observe(){
  const browser = await chromium.launch({ executablePath: process.env.CHROMIUM_PATH, args: ['--disable-background-networking'] })
  const page=await browser.newPage()
  page.setDefaultTimeout(12000)
  page.on('response',r=>{if(r.status()>=400) console.log(r.status(),new URL(r.url()).pathname)})
  await page.goto('http://127.0.0.1:19702/')
  const password=crypto.randomUUID()
  await page.getByText('去注册').click()
  for(const register of [true,false]){
    await page.fill('#username','sv10_'+password.slice(0,8))
    await page.fill('#password',password)
    await page.click('button[type=submit]')
    if(register) await page.getByText('注册成功，请登录。').waitFor()
  }
  for(const file of ['report.mp4','paper-v1.pdf']){
    if(file.endsWith('pdf')) await page.locator('.tabs button').filter({hasText:'论文'}).click()
    await page.locator('input[type=file]').setInputFiles('fixtures/v0.1/'+file)
    await page.getByText('已保存「'+file).waitFor()
    await page.getByRole('button',{name:'刷新资料'}).click()
    await page.locator('article button[data-id]').filter({hasText:file}).click()
  }
  await page.fill('#reuse-question','基线提高了多少个百分点？')
  const url='**/api/reports/from-materials'
  const request=page.waitForRequest(url)
  const response=page.waitForResponse(url)
  await page.getByText('使用已选资料分析').click()
  const req=await request
  await page.getByText('正在模拟分析…').waitFor()
  const res=await response
  assert.equal(res.status(),201)
  const report=await res.json()
  assert.deepEqual(report.calls, { asr: 1, llm: 1 })
  await page.getByText('已保存报告 #'+report.id).waitFor()
  console.log({status:res.status(),id:report.id,calls:report.calls,timing:req.timing(),visibleByMs:Date.now()-req.timing().startTime})
  await page.getByText('上传分析与历史').click()
  await page.getByText('查看详情').click()
  await page.getByText('历史报告 #'+report.id).waitFor()
  console.log('历史详情已验证',report.id)
  await browser.close()
}
observe()
