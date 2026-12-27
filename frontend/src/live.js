import {useEffect,useRef,useState} from 'react'
import {request,path,wsUrl,loadLocal,saveLocal} from './api.js'
export function mergeBalls(existing,incoming,limit=100){
  const map=new Map(existing.map(b=>[b.seq,b]))
  for(const b of incoming) map.set(b.seq,{...map.get(b.seq),...b})
  return [...map.values()].sort((a,b)=>a.seq-b.seq).slice(-limit)
}
export function mergeChat(existing,incoming){
  return [...new Map([...existing,...incoming].map(c=>[c.id,c])).values()].sort((a,b)=>a.timestamp-b.timestamp||a.id.localeCompare(b.id)).slice(-100)
}
function saveScore(snapshot){
  saveLocal('krikbuzz-score-v1',snapshot)
  if(import.meta.env?.PROD&&'serviceWorker' in navigator){
    navigator.serviceWorker.ready.then(reg=>reg.active?.postMessage({type:'CACHE_SCORE',score:snapshot.score})).catch(()=>{})
  }
}
export function useLive(){
  const cached=useRef(loadLocal('krikbuzz-score-v1',null))
  const [score,setScore]=useState(cached.current?.score||null)
  const [balls,setBalls]=useState(cached.current?.balls||[])
  const [connection,setConnection]=useState('connecting')
  const [board,setBoard]=useState([])
  const [messages,setMessages]=useState([])
  const [error,setError]=useState('')
  const [highlights,setHighlights]=useState([])
  const [latest,setLatest]=useState(null)
  const [revision,setRevision]=useState(0)
  const cursor=useRef(cached.current?.seq||0)
  const notificationRef=useRef(false)
  const currentScore=useRef(score)
  const feed=useRef(balls)
  const updateBall=(ball,notify=false)=>{
    if(ball.seq<=cursor.current)return
    cursor.current=ball.seq;currentScore.current=ball.score
    feed.current=mergeBalls(feed.current,[ball]);setBalls(feed.current);setScore(ball.score);setLatest(ball)
    if(ball.highlights)setHighlights(ball.highlights)
    if(notify&&Date.now()-ball.timestamp<10000&&notificationRef.current&&ball.wicket&&typeof Notification!=='undefined'&&Notification.permission==='granted')new Notification('Wicket · Krikbuzz Live',{body:ball.commentary,icon:'/icon.svg'})
    saveScore({score:ball.score,seq:ball.seq,balls:feed.current})
  }
  const refreshBoard=()=>request(path('/leaderboard')).then(d=>setBoard(d.leaderboard)).catch(()=>{})
  const refreshChat=()=>request(path('/chat')).then(d=>setMessages(old=>mergeChat(old,d.messages))).catch(()=>{})
  useEffect(()=>{
    let active=true,socket,timer,delay=600,booted=false
    const connect=()=>{
      if(!active)return
      if(!navigator.onLine){setConnection('offline');timer=setTimeout(connect,2000);return}
      setConnection('connecting');socket=new WebSocket(wsUrl(cursor.current))
      socket.onopen=()=>{if(!active)return;delay=600;setConnection('live');setError('');refreshBoard();refreshChat();setRevision(v=>v+1)}
      socket.onmessage=e=>{
        if(!active)return
        try{
          const data=JSON.parse(e.data)
          if(data.type==='ball'){
            if(data.seq>cursor.current+1){socket.close();return}
            updateBall(data,true)
          }else if(data.type==='commentary'){
            feed.current=feed.current.map(b=>b.seq===data.seq?{...b,commentary:data.commentary}:b);setBalls(feed.current)
            saveScore({score:currentScore.current,seq:cursor.current,balls:feed.current})
          }else if(data.type==='chat')setMessages(old=>mergeChat(old,[data.message]))
          else if(data.type==='leaderboard')setBoard(data.leaderboard)
          else if(data.type==='innings_summary')setHighlights(data.highlights)
        }catch{}
      }
      socket.onclose=()=>{if(!active)return;setConnection(navigator.onLine?'reconnecting':'offline');timer=setTimeout(connect,delay);delay=Math.min(8000,delay*2)}
      socket.onerror=()=>socket.close()
    }
    async function boot(){
      try{
        const match=await request(path())
        if(!active)return
        // Server may be deliberately reset; discard stale local history in that case.
        if(cursor.current>match.seq){cursor.current=0;feed.current=[]}
        const resume=cursor.current>0&&cursor.current<=match.seq
        const since=resume?cursor.current:Math.max(0,match.seq-70)
        const history=await request(path(`/balls?since=${since}`))
        if(!active)return
        feed.current=mergeBalls(resume?feed.current:[],history.balls);setBalls(feed.current)
        const last=feed.current.at(-1);cursor.current=last?.seq??match.seq;currentScore.current=last?.score??match.score
        setScore(currentScore.current);setLatest(last||null)
        const summary=[...feed.current].reverse().find(b=>b.highlights);if(summary)setHighlights(summary.highlights)
        saveScore({score:currentScore.current,seq:cursor.current,balls:feed.current})
      }catch(e){if(active)setError('Could not load live match. Reconnecting…')}
      if(active){booted=true;connect()}
    }
    const online=()=>{if(!booted)return;if(socket?.readyState===WebSocket.OPEN||socket?.readyState===WebSocket.CONNECTING)return;clearTimeout(timer);connect()}
    const offline=()=>{setConnection('offline');socket?.close()}
    window.addEventListener('online',online);window.addEventListener('offline',offline);boot()
    return()=>{active=false;clearTimeout(timer);socket?.close();window.removeEventListener('online',online);window.removeEventListener('offline',offline)}
  },[])
  return {score,balls,connection,board,messages,error,highlights,latest,revision,refreshBoard,notificationRef,addChat:m=>setMessages(old=>mergeChat(old,[m]))}
}
