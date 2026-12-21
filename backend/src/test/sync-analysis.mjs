import assert from 'node:assert/strict'
import { execFile } from 'node:child_process'
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { setTimeout as wait } from 'node:timers/promises'
import { promisify } from 'node:util'

const pid = process.argv[2]
assert.match(pid, /^[1-9]\d*$/)
const run = Date.now()
const dir = resolve('.local/v10', String(run))
mkdirSync(dir, { recursive: true })
console.log(dir)
const api = 'http://127.0.0.1:19711/api/'
const json = data => ({ method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) })
const credentials = json({ username: 'sv_' + run, password: crypto.randomUUID() })
assert.equal((await fetch(api + 'user/register', credentials)).status, 201)
const login = await fetch(api + 'user/login', credentials)
assert.equal(login.status, 200)
const { token } = await login.json()
assert.ok(token)
const headers = { Authorization: 'Bearer ' + token }

async function upload(kind, name, type) {
  const body = new FormData()
  body.append('file', new Blob([readFileSync('fixtures/v0.1/' + name)], { type }), name)
  const response = await fetch(api + kind, { method: 'POST', headers, body })
  assert.equal(response.status, 201)
  return String((await response.json()).id)
}

const options = json({
  videoId: await upload('videos', 'report.mp4', 'video/mp4'),
  paperId: await upload('papers', 'paper-v1.pdf', 'application/pdf'),
  question: '基线提高了多少个百分点？'
})
const now = () => performance.timeOrigin + performance.now()

async function submit(sample) {
  const init = { ...options, headers: { ...options.headers, ...headers, 'X-Sample': sample } }
  const start = now()
  const response = await fetch(api + 'reports/from-materials', init)
  const body = await response.text()
  const end = now()
  assert.equal(response.status, 201, body)
  const { id, calls, answer } = JSON.parse(body)
  const detail = await fetch(api + 'reports/' + id, { headers })
  const saved = await detail.json()
  const read = now()
  assert.equal(detail.status, 200)
  assert.equal(saved.id, id)
  assert.ok(answer)
  assert.equal(saved.answer, answer)
  assert.deepEqual(calls, { asr: 1, llm: 1 })
  return { sample, start, end, read, status: response.status, id, detailStatus: detail.status,
    ...calls, answer, httpMs: end - start, readMs: read - start }
}

async function snapshot(label) {
  await wait(2000)
  const file = resolve(dir, label + '-threads.json')
  await promisify(execFile)('jcmd', [pid, 'Thread.dump_to_file', '-format=json', file])
  const { threadDump } = JSON.parse(readFileSync(file, 'utf8'))
  return threadDump.threadContainers.flatMap(container => container.threads)
}

const all = []
for (let round = 1; round <= 3; round++) {
  for (const n of [1, 4, 16]) {
    const label = round + '-' + n
    const requests = Array.from({ length: n }, (_, i) => submit([run, round, n, i + 1].join('-')))
    const [rows, threads] = await Promise.all([Promise.all(requests), snapshot(label)])
    const log = readFileSync('.local/v10/access/access_log.log', 'utf8')
    for (const row of rows) {
      const entry = log.match(new RegExp('^' + row.sample + ' (.+) 201 /api/reports/from-materials$', 'm'))
      assert.ok(entry, '缺少访问记录 ' + row.sample)
      row.thread = entry[1]
      row.inModel = threads.some(t => t.name === row.thread && t.stack.some(frame => frame.includes('MockLlmClient.generate')))
    }
    writeFileSync(resolve(dir, label + '.json'), JSON.stringify(rows, null, 2))
    all.push(...rows)
    const range = values => [Math.min(...values), Math.max(...values)].map(Math.round)
    console.log(label, range(rows.map(r => r.httpMs)), range(rows.map(r => r.readMs)), rows.filter(r => r.inModel).length)
  }
}
assert.equal(new Set(all.map(r => r.id)).size, 63)
assert.equal(new Set(all.map(r => r.answer)).size, 1)
const fields = ['sample', 'start', 'end', 'read', 'status', 'id', 'detailStatus', 'asr', 'llm', 'thread', 'inModel', 'httpMs', 'readMs']
const lines = all.map(row => fields.map(key => row[key]).join('\t'))
writeFileSync(resolve(dir, 'requests.tsv'), [fields.join('\t'), ...lines, ''].join('\n'))
