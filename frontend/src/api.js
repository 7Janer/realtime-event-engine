export const MATCH='demo'
const base=import.meta.env?.VITE_API_URL||''
export const endpoint=path=>base+path
export async function request(path,{token,method='GET',body,signal}={}){
  const resp=await fetch(endpoint(path),{method,signal,headers:{...(body?{'Content-Type':'application/json'}:{}),...(token?{Authorization:`Bearer ${token}`}:{})},...(body?{body:JSON.stringify(body)}:{})})
  const data=await resp.json().catch(()=>({}))
  if(!resp.ok){const err=new Error(data.error||`Request failed (${resp.status})`);err.status=resp.status;throw err}
  return data
}
export function wsUrl(since){
 const url=new URL(base||location.origin,location.origin);url.protocol=url.protocol==='https:'?'wss:':'ws:';url.pathname='/ws';url.search=new URLSearchParams({matchId:MATCH,since:String(since)});return url.toString()
}
export const path=(suffix='')=>`/api/matches/${MATCH}${suffix}`
export function loadLocal(key,fallback){try{return JSON.parse(localStorage.getItem(key))??fallback}catch{return fallback}}
export function saveLocal(key,value){try{localStorage.setItem(key,JSON.stringify(value))}catch{}}
