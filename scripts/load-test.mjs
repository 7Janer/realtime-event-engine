// Node.js 22+ provides native WebSocket and fetch. Run against the live deployment.
import assert from 'node:assert/strict'
const base=process.argv[2]||'http://localhost:3000'
const count=Number(process.argv[3]||50), rounds=Number(process.argv[4]||5)
assert.ok(count>=2&&rounds>=1)
const match=await fetch(base+'/api/matches/demo').then(r=>{if(!r.ok)throw Error('Match API unreachable');return r.json()})
const initial=match.seq
const clients=[]
function open(since){
 const url=new URL('/ws',base);url.protocol=url.protocol==='https:'?'wss:':'ws:';url.searchParams.set('matchId','demo');url.searchParams.set('since',since)
 const ws=new WebSocket(url), events=new Map();let last=since, error
 ws.addEventListener('message',e=>{
   try{const b=JSON.parse(e.data);if(b.type!=='ball')return;assert.equal(b.seq,last+1,'Gap, duplicate or out-of-order delivery');last=b.seq;events.set(b.seq,{arrival:Date.now(),timestamp:b.timestamp})}
   catch(e){error=e}
 })
 const opened=new Promise((resolve,reject)=>{ws.addEventListener('open',resolve,{once:true});ws.addEventListener('error',reject,{once:true})})
 const c={ws,events,opened,get last(){return last},get error(){return error}};clients.push(c);return c
}
async function until(check,ms=20000){
 const start=Date.now()
 while(!check()){for(const c of clients)if(c.error)throw c.error;if(Date.now()-start>ms)throw Error('Timed out waiting for deliveries');await new Promise(r=>setTimeout(r,25))}
}
try{
 const fans=Array.from({length:count},()=>open(initial))
 await Promise.all(fans.map(c=>c.opened))
 // Ignore initial replay when measuring a delivery sent after every socket is open.
 const baseline=Math.max(...fans.map(c=>c.last))
 for(let seq=baseline+1;seq<=baseline+rounds;seq++){
  await until(()=>fans.every(c=>c.events.has(seq)))
  const arrivals=fans.map(c=>c.events.get(seq).arrival)
  const spread=Math.max(...arrivals)-Math.min(...arrivals)
  assert.ok(spread<=1000,`Ball ${seq}: fan-out spread ${spread}ms exceeds 1 second`)
  console.log(`Ball ${seq}: all ${count} fans, first-to-last ${spread}ms; timestamp-to-last ${Math.max(...arrivals)-fans[0].events.get(seq).timestamp}ms (requires synchronized clocks)`)
 }
 const disconnected=fans[0], last=disconnected.last
 disconnected.ws.close()
 await until(()=>fans[1].last>=last+3)
 const replay=open(last);await replay.opened
 await until(()=>replay.last>=last+3)
 assert.ok(replay.events.has(last+1)&&replay.events.has(last+2)&&replay.events.has(last+3))
 console.log('PASS: ordered replay + live fan-out, no missing or duplicate balls.')
}finally{for(const c of clients)c.ws.close()}
