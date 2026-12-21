import assert from 'node:assert/strict'
import { createHash, randomUUID } from 'node:crypto'
import { readFile } from 'node:fs/promises'

const [, , port, path] = process.argv
const base = 'http://127.0.0.1:' + port + '/api/'
const file = await readFile(path)
const hash = data => createHash('sha256').update(data).digest('hex')
const chunk = 5 * 1024 ** 2
const parts = Math.ceil(file.length / chunk)
assert.ok(parts >= 11)
const credentials = { username: 'sv_' + randomUUID().slice(0, 8), password: randomUUID() }
const json = data => ({ method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) })
assert.ok((await fetch(base + 'user/register', json(credentials))).ok)
const { token } = await (await fetch(base + 'user/login', json(credentials))).json()
async function request(url, options, status) {
  const response = await fetch(base + url, {
    ...options, headers: { ...options.headers, Authorization: 'Bearer ' + token }
  })
  const body = await response.text()
  assert.equal(response.status, status, url + ' ' + body)
  return JSON.parse(body)
}
const init = { fileName: 'test.mp4', fileSize: file.length, fileSha256: hash(file) }
for (const [size, status] of [[0, 400], [2 ** 31 + 1, 413]]) {
  await request('videos/uploads', json({ ...init, fileSize: size }), status)
}
for (const [size, count] of [[chunk, 1], [chunk + 1, 2], [2 ** 31, 410]]) {
  const boundary = await request('videos/uploads', json({ ...init, fileSize: size }), 201)
  assert.equal(boundary.totalChunks, count)
}
const task = await request('videos/uploads', json(init), 201)
assert.equal(task.totalChunks, parts)
const url = 'videos/uploads/' + task.uploadId
const finish = status => request(url + '/complete', { method: 'POST' }, status)
const part = (index, body, status, digest = hash(body)) => request(url + '/parts/' + index, {
  method: 'PUT', body, headers: { 'Content-Type': 'application/octet-stream', 'X-Chunk-SHA256': digest }
}, status)
const bytes = i => file.subarray(i * chunk, (i + 1) * chunk)
const other = { username: 'sv_' + randomUUID().slice(0, 8), password: randomUUID() }
assert.ok((await fetch(base + 'user/register', json(other))).ok)
const login = await (await fetch(base + 'user/login', json(other))).json()
assert.equal((await fetch(base + url + '/complete', {
  method: 'POST', headers: { Authorization: 'Bearer ' + login.token }
})).status, 404)
assert.equal((await finish(409)).code, 'PARTS_INCOMPLETE')
await part(parts, bytes(0), 400)
await part(-1, bytes(0), 400)
await part(0, bytes(0).subarray(1), 400)
await part(parts - 1, bytes(parts - 1).subarray(1), 400)
await part(0, bytes(0), 422, hash(bytes(1)))
for (let i = parts - 1; i >= 0; i--) {
  if (i !== 2) await part(i, bytes(i), 200)
}
await part(0, bytes(0), 200)
await part(0, bytes(1), 409)
assert.deepEqual((await finish(409)).missingParts, [2])
assert.equal((await request('videos', {}, 200)).items.length, 0)
await Promise.all([part(2, bytes(2), 200), part(2, bytes(2), 200)])
const card = await finish(201)
assert.equal(card.sizeBytes, file.length)
assert.equal((await request('videos', {}, 200)).items.length, 1)
const ticket = await request('videos/' + card.id + '/tickets?purpose=stream', { method: 'POST' }, 200)
const original = await fetch(new URL(ticket.url, base))
assert.equal(hash(Buffer.from(await original.arrayBuffer())), init.fileSha256)
const wrong = await request('videos/uploads', json({ ...init, fileSize: chunk }), 201)
const wrongUrl = 'videos/uploads/' + wrong.uploadId
await request(wrongUrl + '/parts/0', {
  method: 'PUT', body: bytes(0), headers: { 'Content-Type': 'application/octet-stream', 'X-Chunk-SHA256': hash(bytes(0)) }
}, 200)
assert.equal((await request(wrongUrl + '/complete', { method: 'POST' }, 422)).code, 'FILE_DIGEST_MISMATCH')
assert.equal((await request('videos', {}, 200)).items.length, 1)
console.log('PASS', parts, card.id, init.fileSha256)
