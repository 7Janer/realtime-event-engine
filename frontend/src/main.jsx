import React,{useEffect,useMemo,useRef,useState} from 'react'
import {createRoot} from 'react-dom/client'
import {Activity,ArrowUpRight,AudioLines,Bell,BellOff,Check,ChevronRight,CircleHelp,Clock3,Flame,LogIn,LogOut,MessageCircle,Mic,Radio,Send,ShieldCheck,Sparkles,Target,Trophy,Users,WifiOff,X} from 'lucide-react'
import {request,path,loadLocal,saveLocal} from './api'
import {useLive} from './live'
import './styles.css'

const teamCodes={'Bengaluru Blazers':'BLR','Mumbai Mavericks':'MUM'}
const teams=['Bengaluru Blazers','Mumbai Mavericks']
const initials=s=>s.split(' ').slice(0,2).map(x=>x[0]).join('').toUpperCase()
const num=n=>Number(n??0).toFixed(2)
const time=t=>t?new Date(t).toLocaleTimeString([],{hour:'2-digit',minute:'2-digit'}):''
const sameTarget=(a,b)=>a&&b&&['cycle','innings','over'].every(k=>a[k]===b[k])
const ballCode=b=>b.wicket?'W':b.extra==='wide'?'Wd':b.extra==='no-ball'?'Nb':b.runs
function Ball({ball:b}){return <span title={b.commentary} className={'ball '+(b.wicket?'wicket':b.extra?'extra':b.runs>=4?'boundary':b.runs===0?'dot':'')}>{ballCode(b)}</span>}
function TeamMark({team,size='normal'}){const mum=team===teams[1];return <span aria-hidden="true" className={`team-mark ${mum?'mumbai':'bengaluru'} ${size}`}>{mum?'M':'B'}<span>{mum?'M':'B'}</span></span>}
function Empty({icon:Icon=Clock3,children}){return <div className="empty"><Icon size={22}/><p>{children}</p></div>}
function Logo(){return <div className="brand"><div className="brand-ball"><span/></div><span>krikbuzz<span className="brand-live">live</span></span></div>}
function Panel({title,eyebrow,icon:Icon,action,children,className=''}){return <section className={'panel '+className}><header className="panel-head"><div>{eyebrow&&<p className="eyebrow">{eyebrow}</p>}<h2>{Icon&&<Icon size={18}/>} {title}</h2></div>{action}</header>{children}</section>}

function Scoreboard({score,balls,connection,latest,notify,toggleNotify}){
  const isLive=connection==='live'
  if(!score)return <div className="scoreboard loading-card"><div className="skeleton"/><div className="skeleton short"/><div className="skeleton"/></div>
  const activeTeam=score.battingTeam,other=score.bowlingTeam,over=Math.floor(score.legalBalls/6)
  const recent=balls.filter(b=>b.cycle===score.cycle&&b.innings===score.innings).slice(-8)
  const status=score.matchEnded?score.result:score.inningsEnded?'Innings complete · chase starting soon':score.target?`${activeTeam} need ${Math.max(0,score.target-score.runs)} runs from ${score.maxOvers*6-score.legalBalls} balls`:`${activeTeam} are batting in the demo`
  return <section className="scoreboard" aria-label="Live scorecard">
    <div className="score-top"><div className="score-meta"><span className="live-dot"/><span>{isLive?'LIVE NOW':'CACHED SCORE'}</span><span className="score-separator"/><span>Match {score.cycle} · {score.maxOvers}-over demo</span></div><button className="icon-btn light" aria-label={notify?'Turn wicket alerts off':'Turn wicket alerts on'} onClick={toggleNotify}>{notify?<Bell size={19}/>:<BellOff size={19}/>}</button></div>
    <div className="match-heading">City League <span>•</span> Match centre</div>
    <div className="score-grid">
      <div className="score-team active-team"><TeamMark team={activeTeam}/><div><span className="team-name">{activeTeam}</span><div className="score-big tabular-nums">{score.runs}<span>/{score.wickets}</span></div><div className="muted-light">{score.overs} / {score.maxOvers} overs</div></div></div>
      <div className="score-vs">VS</div>
      <div className="score-team other-team"><TeamMark team={other}/><div><span className="team-name">{other}</span><div className="other-score">{score.innings===2?`${score.firstInningsRuns}`:'Yet to bat'}</div><div className="muted-light">{score.innings===2?'First innings':'Bowling'}</div></div></div>
    </div>
    <div className="score-progress"><div style={{width:`${Math.min(100,score.legalBalls/(score.maxOvers*6)*100)}%`}}/></div>
    <div className="score-status"><span><Activity size={15}/> {status}</span><span>Innings {score.innings}/2</span></div>
    <div className="score-bottom">
      <div className="stat"><span>RUN RATE</span><strong>{num(score.runRate)}</strong></div>
      <div className="stat"><span>LEGAL BALLS</span><strong>{score.legalBalls}<small>/{score.maxOvers*6}</small></strong></div>
      <div className="recent"><span>RECENT DELIVERIES</span><div className="balls-row">{recent.length?recent.map(b=><Ball key={b.seq} ball={b}/>):<span className="muted-light">Awaiting first ball</span>}</div></div>
    </div>
    <div className="score-watermark" aria-hidden="true"/>
  </section>
}
function Scorecard({score}){
  if(!score)return <Empty>Scorecard will appear when play begins.</Empty>
  return <div className="scorecard-table"><div className="table-summary"><TeamMark team={score.battingTeam} size="small"/><span>{score.battingTeam}</span><strong>{score.runs}/{score.wickets}</strong></div>
    <table><thead><tr><th>Batter</th><th>R</th><th>B</th><th>SR</th></tr></thead><tbody>{score.batters?.map(b=><tr key={b.name}><td><span>{b.name}{b.striker&&<span className="striker">*</span>}</span><small>{b.dismissed?'Out':'Not out'}</small></td><td><strong>{b.runs}</strong></td><td>{b.balls}</td><td>{b.balls?num(b.runs*100/b.balls):'—'}</td></tr>)}</tbody></table>
  </div>
}
function Feed({balls,score,expanded=false}){
  const current=balls.filter(b=>!score||(b.cycle===score.cycle&&b.innings===score.innings))
  const ordered=[...current].reverse().slice(0,expanded?100:12)
  if(!ordered.length)return <Empty icon={Radio}>Waiting for the first delivery.</Empty>
  return <div className="feed-list" role="log" aria-label="Ball-by-ball commentary">{ordered.map(b=><article className={'delivery '+(b.wicket?'delivery-wicket':b.runs>=4?'delivery-boundary':'')} key={b.seq}>
    <div className="delivery-over">{b.over}.{b.ball}<small>#{b.seq}</small></div><Ball ball={b}/><div className="delivery-text min-w-0"><div><span className="delivery-players">{b.bowler} to {b.batter}</span>{b.wicket&&<span className="event-label red">WICKET</span>}{!b.wicket&&b.runs>=4&&<span className="event-label green">{b.runs===6?'SIX':'FOUR'}</span>}</div><p>{b.commentary}</p></div>
    <div className="delivery-score">{b.score.runs}/{b.score.wickets}<small>{time(b.timestamp)}</small></div></article>)}</div>
}
function Predictions({score,auth,askLogin,revision,onSuccess}){
  const [bucket,setBucket]=useState('6-10'),[mine,setMine]=useState([]),[busy,setBusy]=useState(false),[message,setMessage]=useState(''),[err,setErr]=useState('')
  const target=score?.nextPrediction
  useEffect(()=>{
    let active=true
    if(auth?.token)request(path('/predictions/me'),{token:auth.token}).then(d=>{if(active)setMine(d.predictions)}).catch(()=>{})
    else setMine([])
    return()=>{active=false}
  },[auth?.token,target?.cycle,target?.innings,target?.over,revision])
  useEffect(()=>{setMessage('');setErr('')},[target?.cycle,target?.innings,target?.over])
  const existing=mine.find(m=>sameTarget(m,target))
  async function submit(){
    if(!auth){askLogin();return}
    if(!target)return
    setBusy(true);setErr('');setMessage('')
    try{const p=await request(path('/predictions'),{token:auth.token,method:'POST',body:{...target,bucket}});setMine(m=>[p,...m]);setMessage('Prediction locked in!');onSuccess()}
    catch(e){setErr(e.message)}finally{setBusy(false)}
  }
  const options=[['0-5','Economical','🛡'],['6-10','Solid over','⚡'],['11+','Big hitting','🔥']]
  return <Panel title="Predict the next over" icon={Target} className="predict-card" action={<span className="pill open"><span/> OPEN</span>}>
    <div className="panel-body"><div className="predict-context"><span>Innings {target?.innings??'—'} · Over {target?target.over+1:'—'}</span><strong>+10 pts</strong></div><p className="subtle">How many runs will be scored in the next over?</p>
    <div className="bucket-grid" role="group" aria-label="Runs prediction">{options.map(([v,label,emoji])=><button key={v} onClick={()=>setBucket(v)} aria-pressed={(existing?.bucket||bucket)===v} disabled={!!existing||busy} className={'bucket '+((existing?.bucket||bucket)===v?'selected':'')}><span className="bucket-emoji">{emoji}</span><strong>{v}</strong><small>{label}</small></button>)}</div>
    <button className="primary full" disabled={busy||!!existing||!target} onClick={submit}>{existing?<><Check size={16}/> Prediction submitted</>:busy?'Submitting…':auth?'Lock in prediction':'Sign in to predict'} {!existing&&<ChevronRight size={17}/>}</button>
    {err&&<p className="error" role="alert">{err}</p>}{message&&<p className="success" role="status">{message}</p>}
    <p className="tiny">Correct: 10 points · Adjacent bucket: 3 points. Locks when the over starts.</p>
    {mine.length>0&&<details className="prediction-history"><summary>My predictions</summary>{mine.slice(0,5).map(p=><div key={p.id}><span>Match {p.cycle} · I{p.innings} / O{p.over+1} · {p.bucket}</span><b>{p.status==='SCORED'?`+${p.points} pts`:p.status}</b></div>)}</details>}</div>
  </Panel>
}
function Leaderboard({board,auth}){return <Panel title="Fan leaderboard" icon={Trophy} action={<span className="pill soft">LIVE</span>}>
  {board.length?<div className="leader-list">{board.slice(0,10).map((u,i)=><div className={'leader-row '+(u.userId===auth?.user.id?'me':'')} key={u.userId}><span className={'rank rank-'+i}>{String(u.rank).padStart(2,'0')}</span><span className="avatar">{initials(u.name)}</span><div className="leader-name min-w-0"><strong>{u.name}{u.userId===auth?.user.id?' (you)':''}</strong><small>{u.correct} correct · {u.predictions} scored</small></div><b>{u.points}<small> pts</small></b></div>)}</div>:<Empty icon={Trophy}>No predictions yet. Be the first to climb the leaderboard!</Empty>}
</Panel>}
function Ask({auth,askLogin}){
 const [question,setQuestion]=useState(''),[answer,setAnswer]=useState(''),[query,setQuery]=useState(''),[busy,setBusy]=useState(false),[error,setError]=useState('')
 const speech=window.SpeechRecognition||window.webkitSpeechRecognition
 async function submit(q){
  if(!q.trim())return;if(!auth){askLogin();return}
  setQuery(q);setBusy(true);setAnswer('');setError('')
  try{const res=await request(path('/ask'),{method:'POST',body:{question:q},token:auth.token});setAnswer(res.answer);setQuestion('')}
  catch(e){setError(e.message)}finally{setBusy(false)}
 }
 function voice(){try{const r=new speech();r.lang='en-IN';r.onresult=e=>setQuestion(e.results[0][0].transcript);r.onerror=()=>setError('Microphone unavailable. You can type your question.');r.start()}catch{setError('Voice input unavailable.')}}
 return <Panel title="Ask the match" icon={Sparkles} className="ask-panel" action={<span className="pill ai">AI INSIGHTS</span>}>
  <div className="panel-body"><p className="subtle">Ask about live match statistics. Answers use recorded deliveries only.</p>
   <div className="quick-asks">{['Who is the top scorer?','Current run rate?','Who has most wickets?'].map(q=><button key={q} disabled={busy} onClick={()=>submit(q)}>{q}<ArrowUpRight size={12}/></button>)}</div>
   {query&&<div className="ask-result" aria-live="polite"><span className="asked">{query}</span><div className="answer"><Sparkles size={17}/><p>{busy?'Checking the stored match data…':answer||error}</p></div></div>}
   {!query&&error&&<p className="error">{error}</p>}
   <form className="inline-form" onSubmit={e=>{e.preventDefault();submit(question)}}><input aria-label="Ask a question about the match" placeholder="e.g. What is the chase target?" value={question} onChange={e=>setQuestion(e.target.value)} maxLength={500}/>{speech&&<button type="button" className="icon-btn" aria-label="Voice question" onClick={voice}><Mic size={17}/></button>}<button className="send-btn" aria-label="Send question" disabled={busy||!question.trim()}><Send size={16}/></button></form>
  </div>
 </Panel>
}
function Chat({auth,messages,addChat,askLogin}){
 const [text,setText]=useState(''),[busy,setBusy]=useState(false),[error,setError]=useState('')
 const log=useRef();useEffect(()=>{if(log.current)log.current.scrollTop=log.current.scrollHeight},[messages.length])
 async function send(e){e.preventDefault();if(!auth){askLogin();return}if(!text.trim())return;setBusy(true);setError('');try{const m=await request(path('/chat'),{method:'POST',token:auth.token,body:{text}});addChat(m);setText('')}catch(e){setError(e.message)}finally{setBusy(false)}}
 return <Panel title="Fan zone" icon={MessageCircle} action={<span className="pill soft"><ShieldCheck size={12}/> Moderated</span>}>
   <div ref={log} className="chat-log" role="log" aria-label="Live fan chat">{!messages.length?<Empty icon={Users}>No messages yet. Start the conversation.</Empty>:messages.map(m=><article className="chat-message" key={m.id}><span className="avatar chat-avatar">{initials(m.name)}</span><div><div className="chat-meta"><strong>{m.name}{m.userId===auth?.user.id?' (you)':''}</strong><small>{time(m.timestamp)}</small></div><p>{m.text}</p></div></article>)}</div>
   <div className="chat-bottom">{error&&<p className="error" role="alert">{error}</p>}<form className="inline-form" onSubmit={send}><input aria-label="Chat message" placeholder={auth?'Share your thoughts…':'Sign in to join the chat'} value={text} onChange={e=>setText(e.target.value)} maxLength={500}/><button className="send-btn" disabled={busy||(auth&&!text.trim())} aria-label="Send chat message"><Send size={16}/></button></form><span className="tiny">Keep it respectful. Up to 5 messages every 10 seconds.</span></div>
 </Panel>
}
function AuthDialog({close,onAuth}){
 const [signup,setSignup]=useState(false),[data,setData]=useState({email:'',password:'',name:''}),[busy,setBusy]=useState(false),[error,setError]=useState('')
 const dialog=useRef(null)
 useEffect(()=>{dialog.current?.showModal()},[])
 const change=e=>setData(d=>({...d,[e.target.name]:e.target.value}))
 async function submit(e){e.preventDefault();setBusy(true);setError('');try{const result=await request('/api/auth/'+(signup?'signup':'login'),{method:'POST',body:signup?data:{email:data.email,password:data.password}});onAuth(result);close()}catch(e){setError(e.message)}finally{setBusy(false)}}
 return <dialog ref={dialog} className="auth-dialog" onCancel={close} onClick={e=>{if(e.target===dialog.current)close()}}><div className="auth-content"><button className="icon-btn close" aria-label="Close dialog" onClick={close}><X/></button><Logo/><h2>{signup?'Join the fan community':'Welcome back'}</h2><p className="subtle">{signup?'Create an account to predict, chat and ask the match.':'Sign in to make predictions and join live chat.'}</p><form onSubmit={submit}>{signup&&<label>Name<input name="name" required autoComplete="name" maxLength={80} value={data.name} onChange={change}/></label>}<label>Email<input name="email" type="email" required autoComplete="email" value={data.email} onChange={change}/></label><label>Password<input name="password" type="password" required minLength={signup?8:1} maxLength={72} autoComplete={signup?'new-password':'current-password'} value={data.password} onChange={change}/></label>{error&&<p className="error" role="alert">{error}</p>}<button className="primary full" disabled={busy}>{busy?'Please wait…':signup?'Create account':'Sign in'}</button></form><button className="link-button" onClick={()=>{setSignup(!signup);setError('')}}>{signup?'Already a fan? Sign in':'New here? Create an account'}</button></div></dialog>
}
function App(){
 const live=useLive()
 const {score,balls,connection,board,messages,highlights,latest}=live
 const [auth,setAuth]=useState(()=>loadLocal('krikbuzz-auth',null)),[authOpen,setAuthOpen]=useState(false),[tab,setTab]=useState('Overview'),[notify,setNotify]=useState(false),[toast,setToast]=useState('')
 const [adminBusy,setAdminBusy]=useState(false)
 function updateAuth(a){setAuth(a);saveLocal('krikbuzz-auth',a)}
 const signIn=()=>setAuthOpen(true)
 const statusText=({live:'Live connection',connecting:'Connecting',reconnecting:'Reconnecting',offline:'Offline · cached'})[connection]
 async function toggleNotify(){if(notify){setNotify(false);live.notificationRef.current=false;return}if(!('Notification'in window)){setToast('Wicket alerts are not supported in this browser.');return}const p=await Notification.requestPermission();setNotify(p==='granted');live.notificationRef.current=p==='granted';if(p!=='granted')setToast('Enable notifications in your browser to receive wicket alerts.')}
 async function simulate(){setAdminBusy(true);try{await request(path('/simulate'),{method:'POST',token:auth.token});setToast('Delivery simulated.')}catch(e){setToast(e.message)}finally{setAdminBusy(false)}}
 useEffect(()=>{if(!toast)return;const t=setTimeout(()=>setToast(''),4500);return()=>clearTimeout(t)},[toast])
 return <>
   <a className="skip-link" href="#main">Skip to match</a>
   <header className="topbar"><div className="nav-inner"><Logo/><div className="nav-center"><span className="nav-active"><Radio size={16}/> Live matches</span><span className="nav-divider"/> <span>City League</span></div><div className="nav-actions"><span className={'connection '+connection}><span/>{statusText}</span>{auth?<><span className="profile-name"><span className="avatar profile-avatar">{initials(auth.user.name)}</span>{auth.user.name}</span><button className="icon-btn" aria-label="Sign out" title="Sign out" onClick={()=>updateAuth(null)}><LogOut size={19}/></button></>:<button className="nav-signin" onClick={signIn}><LogIn size={17}/> Sign in</button>}</div></div></header>
   <main id="main" className="page w-full"><div className="breadcrumb"><span>Cricket</span><ChevronRight size={14}/><span>City League</span><ChevronRight size={14}/><strong>Live match</strong></div>
   <div className="page-title"><div><div className="title-tag"><span className="live-small"/> ALWAYS LIVE DEMO</div><h1>Match centre<span>.</span></h1><p>Your front-row seat to every delivery.</p></div><div className="fixture"><TeamMark team={teams[0]} size="small"/><span>BLR</span><small>v</small><TeamMark team={teams[1]} size="small"/><span>MUM</span></div></div>
   {connection!=='live'&&<div className="connection-banner" role="status"><WifiOff size={18}/><span>{connection==='offline'?'You are offline. Showing your last saved scorecard.':live.error||'Connecting to the live feed. Missed balls will be replayed automatically.'}</span></div>}
   <Scoreboard score={score} balls={balls} connection={connection} latest={latest} notify={notify} toggleNotify={toggleNotify}/>
   <div className="tabs" role="tablist" aria-label="Match information">{['Overview','Scorecard','Commentary','Predictions','Fan zone','Ask the match'].map(t=><button role="tab" aria-selected={tab===t} onClick={()=>setTab(t)} key={t} className={tab===t?'tab active':'tab'}>{t}</button>)}{auth?.user.role==='ADMIN'&&<button className="admin-button" onClick={simulate} disabled={adminBusy}>Simulate ball</button>}</div>
   <div className="content-grid">
    <div className="main-column">
      {(tab==='Overview'||tab==='Scorecard')&&<Panel title="Batting scorecard" icon={Activity} action={<span className="pill soft">INNINGS {score?.innings||1}</span>}><Scorecard score={score}/></Panel>}
      {(tab==='Overview'||tab==='Commentary')&&<Panel title="Ball-by-ball" icon={Radio} action={<span className="pill open"><span/> LIVE FEED</span>}><Feed balls={balls} score={score} expanded={tab==='Commentary'}/>{tab==='Overview'&&balls.length>12&&<button className="view-all" onClick={()=>setTab('Commentary')}>View full commentary <ChevronRight size={16}/></button>}</Panel>}
      {tab==='Predictions'&&<><Predictions score={score} auth={auth} askLogin={signIn} revision={live.revision} onSuccess={live.refreshBoard}/><Leaderboard board={board} auth={auth}/></>}
      {tab==='Ask the match'&&<Ask auth={auth} askLogin={signIn}/>}
      {tab==='Fan zone'&&<Chat auth={auth} messages={messages} addChat={live.addChat} askLogin={signIn}/>}
      {highlights.length>0&&(tab==='Overview'||tab==='Scorecard')&&<Panel title="Latest innings highlights" icon={Sparkles}><div className="panel-body summary-list">{highlights.map((h,i)=><div key={h}><span>{i+1}</span>{h}</div>)}</div></Panel>}
      {tab==='Overview'&&<Ask auth={auth} askLogin={signIn}/>}
      {tab==='Scorecard'&&<Ask auth={auth} askLogin={signIn}/>}
    </div>
    <aside className="side-column">{tab!=='Predictions'&&<><Predictions score={score} auth={auth} askLogin={signIn} revision={live.revision} onSuccess={live.refreshBoard}/><Leaderboard board={board} auth={auth}/></>}{tab!=='Fan zone'&&<Chat auth={auth} messages={messages} addChat={live.addChat} askLogin={signIn}/>} {tab==='Fan zone'&&<Ask auth={auth} askLogin={signIn}/>}</aside>
   </div>
   <footer className="footer"><Logo/><span>Simulated cricket · Real-time score updates · Grounded AI insights</span><span><ShieldCheck size={14}/> Demo match data</span></footer>
   </main>
   {authOpen&&<AuthDialog close={()=>setAuthOpen(false)} onAuth={updateAuth}/>}
   {toast&&<div role="status" className="toast">{toast}<button className="icon-btn" aria-label="Dismiss" onClick={()=>setToast('')}><X size={16}/></button></div>}
 </>
}
createRoot(document.getElementById('root')).render(<App/>)
if(import.meta.env.PROD&&'serviceWorker' in navigator)window.addEventListener('load',()=>navigator.serviceWorker.register('/sw.js').catch(()=>{}))
