import assert from 'node:assert/strict'
import { createHash, randomUUID } from 'node:crypto'
import { createReadStream, readFileSync, statSync } from 'node:fs'
import { createServer } from 'node:http'
import { once } from 'node:events'
import { setTimeout as wait } from 'node:timers/promises'

// 仅在隔离环境运行。真实下载器访问本机媒体源，测试账号与每轮请求独立。
const [, , video, silent, large] = process.argv
const origin = 'http://127.0.0.1:19608'
const api = 'http://127.0.0.1:19601/api/'
const fingerprint = data => createHash('sha256').update(data).digest('hex')
const source = readFileSync(video)
assert.ok(source.length <= 50 * 1024 ** 2)
assert.ok(statSync(large).size > 50 * 1024 ** 2)
let redirected = false
let started = 0
const elapsed = () => Math.round(performance.now() - started)
const slow = Promise.withResolvers()
const server = createServer(async (req, res) => {
  const path = new URL(req.url, origin).pathname
  if (path === '/redirect.mp4') {
    res.writeHead(302, { Location: origin + '/target.mp4' }).end()
    return
  }
  if (path === '/target.mp4') redirected = true
  if (path === '/timeout.mp4') return
  if (path === '/slow.mp4') {
    console.log('源站收到请求', elapsed())
    slow.resolve()
    await wait(5000)
    console.log('源站开始响应', elapsed())
    res.on('finish', () => console.log('源站发送结束', elapsed()))
  }
  const file = path === '/silent.mp4' ? silent : path === '/large.mp4' ? large : video
  const size = statSync(file).size
  const invalid = path === '/invalid.mp4'
  res.writeHead(200, { 'Content-Type': 'video/mp4', 'Content-Length': invalid ? 128 : size })
  if (invalid) return res.end(source.subarray(0, 128))
  if (path === '/partial.mp4') {
    const half = createReadStream(file, { end: Math.floor(size / 2) - 1 })
    half.pipe(res, { end: false })
    await once(half, 'end')
    await wait(100)
    res.destroy()
    return
  }
  const stream = createReadStream(file)
  res.on('close', () => stream.destroy())
  stream.pipe(res)
})
server.listen(19608, '127.0.0.1')
await once(server, 'listening')
if (process.argv.includes('--serve')) {
  console.log('就绪', origin)
} else {
  const json = data => ({ method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) })
  const credentials = json({ username: 'import_' + randomUUID().slice(0, 8), password: randomUUID() })
  assert.equal((await fetch(api + 'user/register', credentials)).status, 201)
  const { token } = await (await fetch(api + 'user/login', credentials)).json()
  const headers = { Authorization: 'Bearer ' + token }
  const list = async () => (await (await fetch(api + 'videos', { headers })).json()).items
  async function submit(url, expected, base = api) {
    const start = performance.now()
    const options = json({ url })
    const response = await fetch(base + 'videos/import', { ...options, headers: { ...options.headers, ...headers } })
    const result = await response.json()
    console.log(new URL(url).pathname, response.status, result.code || result.id, Math.round(performance.now() - start))
    assert.equal(response.status, expected, result.message)
    assert.ok(!JSON.stringify(result).includes('sv05a_private_probe'))
    return result
  }
  assert.equal((await fetch(api + 'videos/import', json({ url: origin + '/source.mp4' }))).status, 401)
  await submit('http://127.0.0.1:19607/source.mp4', 400)
  await submit(origin + '/page', 400)
  await submit(origin + '/redirect.mp4', 502)
  assert.equal(redirected, false)
  await submit(origin + '/partial.mp4?token=sv05a_private_probe', 502)
  await submit(origin + '/invalid.mp4', 422)
  await submit(origin + '/large.mp4', 502)
  await submit(origin + '/source.mp4', 503, 'http://127.0.0.1:19603/api/')
  assert.equal((await list()).length, 0)
  const first = await submit(origin + '/source.mp4?token=sv05a_private_probe', 201)
  assert.equal(first.hasAudio, true)
  assert.equal(first.hasCover, true)
  const ticket = await (await fetch(api + 'videos/' + first.id + '/tickets?purpose=stream', { method: 'POST', headers })).json()
  const data = await (await fetch(new URL(ticket.url, api))).arrayBuffer()
  assert.equal(fingerprint(Buffer.from(data)), fingerprint(source))
  console.log('原件摘要', fingerprint(source))
  started = performance.now()
  console.log('同步请求开始', new Date().toISOString(), 0)
  const pending = submit(origin + '/slow.mp4', 201)
  await Promise.race([slow.promise, pending])
  await submit(origin + '/source.mp4', 429)
  assert.equal((await pending).id, first.id)
  console.log('收到资料卡', elapsed())
  assert.ok(elapsed() >= 5000)
  assert.equal((await list()).length, 1)
  const second = await submit(origin + '/silent.mp4', 201)
  assert.equal(second.hasAudio, false)
  await submit(origin + '/timeout.mp4', 504)
  assert.equal((await list()).length, 2)
  console.log('PASS')
  server.close()
}
