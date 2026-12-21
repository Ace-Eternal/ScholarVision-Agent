import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import { fileURLToPath } from 'node:url'

// 两个本机实例共享隔离库、Redis 前缀和私有桶。每轮只操作新建账号的资料。
const a = 'http://127.0.0.1:' + Number(process.argv[2])
const b = 'http://127.0.0.1:' + Number(process.argv[3])
const sample = fileURLToPath(new URL('../../../fixtures/v0.1/report.mp4', import.meta.url))
const source = readFileSync(sample)

async function request(url, status, options) {
  const response = await fetch(url, options)
  if (response.status !== status) {
    assert.fail(new URL(url).pathname + ' ' + response.status + ' ' + (await response.text()).slice(0, 200))
  }
  return response
}

async function account() {
  const options = {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'media_' + crypto.randomUUID().slice(0, 8), password: crypto.randomUUID() })
  }
  await request(a + '/api/user/register', 201, options)
  const login = await (await request(a + '/api/user/login', 200, options)).json()
  return { Authorization: 'Bearer ' + login.token }
}

async function upload(headers, data, status = 201) {
  const body = new FormData()
  body.append('file', new Blob([data], { type: 'video/mp4' }), 'report.mp4')
  return (await request(a + '/api/videos', status, { method: 'POST', headers, body })).json()
}

async function ticket(headers, id, purpose, status = 200) {
  const path = '/api/videos/' + id + '/tickets?purpose=' + purpose
  return (await (await request(a + path, status, { method: 'POST', headers })).json()).url
}

test('同名上传、跨实例读取、撤销访问和重新上传', async () => {
  const headers = await account()
  const other = await account()
  const video = await upload(headers, source)
  const second = await upload(other, source)
  assert.equal(video.hasAudio, true)
  assert.equal(video.hasCover, true)
  assert.equal((await upload(headers, source)).id, video.id)
  const path = '/api/videos/' + video.id
  const cover = await request(b + path + '/cover', 200, { headers })
  assert.equal(cover.headers.get('content-type'), 'image/jpeg')
  await cover.arrayBuffer()
  await ticket(other, video.id, 'stream', 404)
  await request(b + path, 404, { method: 'DELETE', headers: other })
  const url = b + await ticket(headers, video.id, 'stream')
  await request(url.replace('/stream?', '/audio?'), 401)
  for (const [range, start, end] of [['0-1023', 0, 1024], ['65536-66559', 65536, 66560],
    ['65536-', 65536, source.length], ['-1024', source.length - 1024, source.length]]) {
    const part = await request(url, 206, { headers: { Range: 'bytes=' + range } })
    assert.equal(part.headers.get('content-range'), 'bytes ' + start + '-' + (end - 1) + '/' + source.length)
    assert.deepEqual(Buffer.from(await part.arrayBuffer()), source.subarray(start, end))
  }
  const invalid = await request(url, 416, { headers: { Range: 'bytes=' + source.length + '-' } })
  assert.equal(invalid.headers.get('content-range'), 'bytes */' + source.length)
  const audio = b + await ticket(headers, video.id, 'audio')
  const interrupted = await request(audio, 200)
  await interrupted.body.cancel()
  const mp3 = Buffer.from(await (await request(audio, 200)).arrayBuffer())
  execFileSync('ffmpeg', ['-v', 'error', '-xerror', '-i', 'pipe:0', '-f', 'null', '-'], { input: mp3 })
  const responses = await Promise.all([a, b].map(host => fetch(host + path, { method: 'DELETE', headers })))
  assert.deepEqual(responses.map(r => r.status).sort(), [200, 404])
  const deletion = responses.find(r => r.ok)
  assert.equal((await deletion.json()).cleaned, true)
  await request(url, 404)
  await request(audio, 404)
  await request(b + path + '/cover', 404, { headers })
  assert.equal((await (await request(b + '/api/videos', 200, { headers })).json()).items.length, 0)
  const otherUrl = a + await ticket(other, second.id, 'stream')
  assert.deepEqual(Buffer.from(await (await request(otherUrl, 200)).arrayBuffer()), source)
  assert.notEqual((await upload(headers, source)).id, video.id)
  await request(url, 404)
  await request(b + '/api/user/logout', 204, { method: 'POST', headers: other })
  await request(otherUrl, 401)
})

if (process.argv[4]) test('存储不可达时立即撤销访问并返回清理未完成', async () => {
  const offline = 'http://127.0.0.1:' + Number(process.argv[4])
  const headers = await account()
  const video = await upload(headers, source)
  const stream = await ticket(headers, video.id, 'stream')
  await request(offline + stream, 503)
  const result = await request(offline + '/api/videos/' + video.id, 200, { method: 'DELETE', headers })
  assert.equal((await result.json()).cleaned, false)
  await request(b + stream, 404)
})

test('静音短视频可播放，损坏视频被拒绝', async () => {
  const headers = await account()
  const silent = execFileSync('ffmpeg', ['-v', 'error', '-i', sample, '-t', '0.5', '-an',
    '-c:v', 'copy', '-movflags', 'frag_keyframe+empty_moov', '-f', 'mp4', 'pipe:1'])
  const video = await upload(headers, silent)
  assert.equal(video.hasAudio, false)
  assert.equal(video.hasCover, true)
  await ticket(headers, video.id, 'audio', 422)
  const url = b + await ticket(headers, video.id, 'stream')
  assert.deepEqual(Buffer.from(await (await request(url, 200)).arrayBuffer()), silent)
  await upload(headers, source.subarray(0, 20), 422)
  const voiced = await upload(headers, source)
  assert.notEqual(voiced.id, video.id)
  await request(a + '/api/videos/' + voiced.id, 200, { method: 'DELETE', headers })
  assert.deepEqual(Buffer.from(await (await request(url, 200)).arrayBuffer()), silent)
})
