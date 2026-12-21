import assert from 'node:assert/strict'
import { createHash, randomUUID } from 'node:crypto'
import { readFile } from 'node:fs/promises'

// 两个本机实例共享隔离库、Redis 和私有桶。仅操作本次注册的账号。
const [, , first, second, path] = process.argv
const base = port => 'http://127.0.0.1:' + Number(port) + '/api/'
const a = base(first)
const b = base(second)
assert.notEqual(a, b)
const file = await readFile(path)
const chunk = 5 * 1024 ** 2
assert.equal(file.length, 5 * chunk)
const bytes = index => file.subarray(index * chunk, (index + 1) * chunk)
const hash = data => createHash('sha256').update(data).digest('hex')
const post = { method: 'POST' }
const remove = { method: 'DELETE' }
const json = data => ({ ...post, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) })

async function request(url, status, options = {}, auth = {}) {
  const response = await fetch(url, { ...options, headers: { ...options.headers, ...auth } })
  const body = await response.text()
  assert.ok([status].flat().includes(response.status), url + ' ' + response.status + ' ' + body.slice(0, 200))
  if (body) return JSON.parse(body)
}

async function account() {
  const login = json({ username: 'resume_' + randomUUID().slice(0, 8), password: randomUUID() })
  await request(a + 'user/register', 201, login)
  const { token } = await request(a + 'user/login', 200, login)
  return { Authorization: 'Bearer ' + token }
}

const owner = await account()
const other = await account()
const uploads = 'videos/uploads'
const init = (server, data) => request(server + uploads, 201,
  json({ fileName: 'report.mp4', fileSize: data.length, fileSha256: hash(data) }), owner)
const part = (server, task, index, body, status = 200, auth = owner) =>
  request(server + task + '/parts/' + index, status, {
    method: 'PUT', body, headers: { 'Content-Type': 'application/octet-stream', 'X-Chunk-SHA256': hash(body) }
  }, auth)
const initial = await init(a, file)
assert.ok(Math.abs(Date.parse(initial.expiresAt) - Date.now() - 86400000) < 60000, '任务应在 24 小时后过期')
const task = uploads + '/' + initial.uploadId
const complete = server => request(server + task + '/complete', [200, 201], post, owner)
await request(b + task, 404, {}, other)
await part(b, task, 0, bytes(0), 404, other)
await request(b + task, 404, remove, other)
await request(b + task + '/complete', 404, post, other)

for (const i of [0, 1, 3]) await part(a, task, i, bytes(i))
const resumed = await init(b, file)
assert.equal(uploads + '/' + resumed.uploadId, task)
assert.deepEqual(resumed.uploadedParts, [0, 1, 3])
assert.deepEqual((await request(b + task + '/complete', 409, post, owner)).missingParts, [2, 4])
const changed = Buffer.from(file)
changed[chunk - 1] ^= 1
const different = await init(b, changed)
assert.notEqual(different.uploadId, resumed.uploadId)
assert.deepEqual(different.uploadedParts, [])
const abandoned = uploads + '/' + different.uploadId
const changedPart = changed.subarray(0, chunk)
await part(a, abandoned, 0, changedPart)
await request(b + abandoned, 204, remove, owner)
await request(a + abandoned + '/complete', 410, post, owner)
await part(a, abandoned, 1, bytes(1), 410)
await part(b, task, 0, changedPart, 409)
await Promise.all([a, b].map(server => part(server, task, 2, bytes(2))))
assert.deepEqual((await request(a + task, 200, {}, owner)).uploadedParts, [0, 1, 2, 3])
await part(b, task, 4, bytes(4))

const [one, two] = await Promise.all([complete(a), complete(b)])
assert.ok(one.id)
assert.equal(two.id, one.id)
assert.equal((await complete(b)).id, one.id)
const done = await request(b + task, 200, {}, owner)
assert.equal(done.status, 'COMPLETED')
assert.equal(done.videoId, one.id)
assert.deepEqual((await request(a + 'videos', 200, {}, owner)).items.map(item => item.id), [one.id])
const video = 'videos/' + one.id
const ticket = await request(a + video + '/tickets?purpose=stream', 200, post, owner)
const original = await fetch(new URL(ticket.url, b))
assert.equal(original.status, 200)
assert.equal(hash(Buffer.from(await original.arrayBuffer())), hash(file))
await request(a + video, 200, remove, owner)
await request(b + task + '/complete', 410, post, owner)
assert.equal((await request(b + 'videos', 200, {}, owner)).items.length, 0)
console.log('PASS', { completed: resumed.uploadId.slice(0, 8), abandoned: different.uploadId.slice(0, 8),
  videoId: one.id, sha256: hash(file) })
