const CACHE='krikbuzz-shell-v3';
let cacheWrites=Promise.resolve();
const escapeHtml=value=>String(value??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
function offlinePage(score){
  const batters=Array.isArray(score.batters)?score.batters:[];
  const rows=batters.map(b=>`<tr><td>${escapeHtml(b.name)}${b.striker?' *':''}</td><td>${escapeHtml(b.runs)}</td><td>${escapeHtml(b.balls)}</td></tr>`).join('');
  return `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Krikbuzz Live — Offline scorecard</title><style>
body{font-family:system-ui,sans-serif;background:#f3f6f4;color:#173c2e;margin:0;padding:20px;max-width:750px;margin-inline:auto}h1{font-size:26px;letter-spacing:-1px}p{line-height:1.5}.connection.offline{color:#795b1e;background:#fff3cf;padding:14px;border-radius:10px}.card{background:#183f32;color:white;padding:20px;border-radius:14px;margin:16px 0}.score-big{font-size:54px;font-weight:800;margin:8px 0}.table{background:white;border:1px solid #dce8dd;border-radius:12px;overflow:hidden}table{border-collapse:collapse;width:100%}th,td{text-align:left;padding:12px;border-bottom:1px solid #edf2ed}a{color:#206644;font-weight:700;display:inline-block;padding:12px 0}small{color:#7b9282}
</style></head><body><h1>krikbuzz live</h1><p class="connection offline">Offline · Your last saved scorecard. Live updates will resume after reconnecting.</p><section class="card"><div>Match ${escapeHtml(score.cycle)} · Innings ${escapeHtml(score.innings)}</div><h2>${escapeHtml(score.battingTeam)} vs ${escapeHtml(score.bowlingTeam)}</h2><div class="score-big">${escapeHtml(score.runs)}/${escapeHtml(score.wickets)}</div><p>${escapeHtml(score.overs)} / ${escapeHtml(score.maxOvers)} overs · Run rate ${escapeHtml(score.runRate)}</p>${score.result?`<p>${escapeHtml(score.result)}</p>`:''}</section><section class="table"><table><thead><tr><th>Batter</th><th>Runs</th><th>Balls</th></tr></thead><tbody>${rows}</tbody></table></section><a href="/">Reconnect to live match</a><p><small>Saved from your most recent live delivery. This is not a current score.</small></p><script>window.addEventListener("online",()=>location.reload());</script></body></html>`;
}
self.addEventListener('install',event=>event.waitUntil((async()=>{
  const cache=await caches.open(CACHE);
  const root=await fetch('/');
  if(!root.ok)throw new Error('Could not cache app shell');
  await cache.put('/',root.clone());
  const html=await root.text();
  const assets=[...html.matchAll(/(?:src|href)="(\/assets\/[^"]+)"/g)].map(m=>m[1]);
  await cache.addAll([...new Set([...assets,'/icon.svg','/manifest.webmanifest'])]);
  await self.skipWaiting();
})()));
self.addEventListener('activate',event=>event.waitUntil((async()=>{
  for(const key of await caches.keys())if(key!==CACHE)await caches.delete(key);
  await self.clients.claim();
})()));
self.addEventListener('message',event=>{
  if(event.data?.type!=='CACHE_SCORE'||!event.data.score)return;
  const score=event.data.score;
  cacheWrites=cacheWrites.catch(()=>{}).then(()=>caches.open(CACHE)).then(cache=>cache.put('/offline-scorecard',new Response(offlinePage(score),{headers:{'Content-Type':'text/html; charset=utf-8'}})));
  event.waitUntil(cacheWrites);
});
self.addEventListener('fetch',event=>{
  const url=new URL(event.request.url);
  if(event.request.method!=='GET'||url.origin!==self.location.origin||url.pathname.startsWith('/api/')||url.pathname==='/ws')return;
  if(event.request.mode==='navigate'){
    // Standalone scorecard HTML needs no scripts or network on an offline reload.
    event.respondWith((async()=>{
      try{
        const response=await fetch(event.request);
        if(response.ok)return response;
      }catch{}
      return (await caches.match('/offline-scorecard'))||(await caches.match('/'))||new Response('Offline. Visit the live match once while connected.',{status:503});
    })());
  }else if(url.pathname.startsWith('/assets/')||url.pathname==='/icon.svg'||url.pathname==='/manifest.webmanifest'){
    event.respondWith(caches.match(event.request).then(async found=>{
      if(found)return found;const response=await fetch(event.request);
      if(response.ok){const cache=await caches.open(CACHE);await cache.put(event.request,response.clone());}
      return response;
    }));
  }
});
