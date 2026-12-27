const CACHE='krikbuzz-shell-v1';
self.addEventListener('install',event=>event.waitUntil((async()=>{
  const cache=await caches.open(CACHE);
  const root=await fetch('/');
  if(!root.ok) throw new Error('Could not cache app shell');
  await cache.put('/',root.clone());
  const html=await root.text();
  const assets=[...html.matchAll(/(?:src|href)="(\/assets\/[^"]+)"/g)].map(m=>m[1]);
  await cache.addAll([...new Set([...assets,'/icon.svg','/manifest.webmanifest'])]);
  await self.skipWaiting();
})()));
self.addEventListener('activate',event=>event.waitUntil((async()=>{
  for(const key of await caches.keys()) if(key!==CACHE)await caches.delete(key);
  await self.clients.claim();
})()));
self.addEventListener('fetch',event=>{
  const url=new URL(event.request.url);
  if(event.request.method!=='GET'||url.origin!==self.location.origin||url.pathname.startsWith('/api/')||url.pathname==='/ws')return;
  if(event.request.mode==='navigate'){
    event.respondWith(fetch(event.request).catch(()=>caches.match('/')));
  } else if(url.pathname.startsWith('/assets/')||url.pathname==='/icon.svg'||url.pathname==='/manifest.webmanifest'){
    event.respondWith(caches.match(event.request).then(found=>found||fetch(event.request)));
  }
});
