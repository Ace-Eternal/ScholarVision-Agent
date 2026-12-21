import assert from 'node:assert/strict'
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { setTimeout as wait } from 'node:timers/promises'

const run = Date.now()
const dir = resolve('.local/v10async', String(run))
mkdirSync(dir, { recursive: true })
console.log(dir)
const port = process.env.SV_API_PORT || '19721'
assert.match(port, /^\d+$/)
const api = 'http://127.0.0.1:' + port + '/api/'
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

const rows = []
async function submit(round,n,i) {
  const start = now()
  const res = await fetch(api+'analysis-tasks',{...options,headers:{...headers,...options.headers}})
  const data = await res.json()
  const r = {round,n,i,start,status:res.status,ms:now()-start,...data}
  rows.push(r)
  if(res.status===503) return assert.equal(data.code,'ANALYSIS_BUSY')
  assert.equal(res.status,202,JSON.stringify(data))
  assert.ok(data.taskId)
  if(round===0) return
  for(let count=0;count<400;count++) {
    await wait(100)
    const state = await (await fetch(api+'analysis-tasks/'+data.taskId,{headers})).json()
    if(['QUEUED','RUNNING'].includes(state.status)) continue
    assert.equal(state.status,'SUCCEEDED',JSON.stringify(state))
    const detail = await fetch(api+'reports/'+state.reportId,{headers})
    const report = await detail.json()
    assert.equal(detail.status,200)
    assert.ok(report.answer)
    assert.equal(String(report.id),String(state.reportId))
    Object.assign(r,{reportId:state.reportId,readMs:now()-start})
    return
  }
  throw Error('超时')
}
async function group(round,n) {
  await Promise.all(Array.from({length:n},(_,i)=>submit(round,n,i+1)))
  writeFileSync(resolve(dir,'rows.json'),JSON.stringify(rows,null,2))
  const accepted=rows.filter(r=>r.round===round&&r.n===n&&r.status===202)
  console.log(round,n,accepted.length,accepted.map(r=>r.taskId))
  // 热线程池可能在工人取走队首之前瞬间填满，突发流量只断言容量上限。
  assert.ok(accepted.length >= Math.min(n, 3) && accepted.length <= Math.min(n, 5))
}
if (process.argv[2] === 'stop') {
  // 先确认两个工人已经开始执行，再填满队列，避免把线程调度时序当成容量。
  await Promise.all([submit(0, 6, 1), submit(0, 6, 2)])
  for (const row of rows) {
    assert.equal(row.status, 202)
    for (let attempt = 0; attempt < 40; attempt++) {
      const response = await fetch(api + 'analysis-tasks/' + row.taskId, { headers })
      const task = await response.json()
      if (task.status === 'RUNNING') break
      assert.equal(task.status, 'QUEUED')
      assert.ok(attempt < 39, '等待工人启动超时')
      await wait(50)
    }
  }
  for (let i = 3; i <= 6; i++) await submit(0, 6, i)
  writeFileSync(resolve(dir, 'rows.json'), JSON.stringify(rows, null, 2))
  assert.deepEqual(rows.map(row => row.status), [202, 202, 202, 202, 202, 503])
  console.log(rows.map(row => row.taskId ?? row.code))
} else {
  for(let round=1;round<=3;round++) for(const n of [1,4,16]) await group(round,n)
}
