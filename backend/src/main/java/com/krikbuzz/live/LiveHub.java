package com.krikbuzz.live;

import java.net.URI;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;
import jakarta.annotation.PreDestroy;

/** Replay first, then drain buffered live events; each socket has one serial writer. */
@Component
class LiveHub extends TextWebSocketHandler {
    private static final int QUEUE_LIMIT=1024;
    private record Outbound(Map<String,Object> event,TextMessage message) {}
    private final MatchStore store;
    private final Json json;
    private final ConcurrentMap<String,Client> clients=new ConcurrentHashMap<>();
    private final ExecutorService writers=Executors.newFixedThreadPool(24,r->{Thread t=new Thread(r,"socket-writer");t.setDaemon(true);return t;});
    private final ExecutorService replays=Executors.newFixedThreadPool(16,r->{Thread t=new Thread(r,"socket-replay");t.setDaemon(true);return t;});
    LiveHub(MatchStore store,Json json){this.store=store;this.json=json;}
    private final class Client {
        final WebSocketSession socket;
        final String match;
        long cursor;
        boolean replaying=true;
        final AtomicBoolean draining=new AtomicBoolean();
        final ArrayDeque<Outbound> queue=new ArrayDeque<>();
        Client(WebSocketSession socket,String match,long since){this.socket=socket;this.match=match;this.cursor=since;}
        synchronized boolean offer(Outbound event){
            if(queue.size()>=QUEUE_LIMIT){close(this,CloseStatus.SESSION_NOT_RELIABLE);return false;}
            queue.addLast(event);
            if(!replaying) schedule();
            return true;
        }
        synchronized void doneReplay(){replaying=false;schedule();}
        void schedule(){if(draining.compareAndSet(false,true)) writers.execute(this::drain);}
        void send(Map<String,Object> event) throws Exception{socket.sendMessage(new TextMessage(json.write(event)));}
        void sendOrdered(Outbound outbound) throws Exception{
            Map<String,Object> event=outbound.event();
            if(!"ball".equals(event.get("type"))){socket.sendMessage(outbound.message());return;}
            long seq=((Number)event.get("seq")).longValue();
            if(seq<=cursor)return;
            if(seq!=cursor+1){
                for(var missing:store.balls(match,cursor)){
                    long next=((Number)missing.get("seq")).longValue();
                    if(next<=cursor)continue;
                    if(next!=cursor+1)throw new IllegalStateException("Missing persisted ball");
                    send(missing);cursor=next;
                }
            } else {socket.sendMessage(outbound.message());cursor=seq;}
        }
        void replay(){
            try{
                for(var ball:store.balls(match,cursor))sendOrdered(new Outbound(ball,new TextMessage(json.write(ball))));
                send(Map.of("type","ready","seq",cursor));
                doneReplay();
            }catch(Exception e){close(this,CloseStatus.SERVER_ERROR);}
        }
        void drain(){
            try{
                while(socket.isOpen()){
                    Outbound event;
                    synchronized(this){event=queue.pollFirst();if(event==null)return;}
                    sendOrdered(event);
                }
            }catch(Exception e){close(this,CloseStatus.SERVER_ERROR);}
            finally{
                synchronized(this){draining.set(false);if(socket.isOpen()&&!replaying&&!queue.isEmpty())schedule();}
            }
        }
    }
    @Override public void afterConnectionEstablished(WebSocketSession session) throws Exception{
        URI uri=session.getUri();
        if(uri==null){session.close(CloseStatus.BAD_DATA);return;}
        var params=UriComponentsBuilder.fromUri(uri).build().getQueryParams();
        String match=params.getFirst("matchId");String sinceText=params.getFirst("since");
        long since;
        try{
            since=sinceText==null?0:Long.parseLong(sinceText);
            if(match==null||since<0||since>store.row(match,false).seq()){session.close(CloseStatus.BAD_DATA);return;}
        }catch(Exception e){session.close(CloseStatus.BAD_DATA);return;}
        Client c=new Client(session,match,since);
        // Register before the database replay: new commits enter the buffer, not the socket.
        clients.put(session.getId(),c);
        replays.execute(c::replay);
    }
    void deliver(String match,Map<String,Object> event){
        Outbound outbound=new Outbound(event,new TextMessage(json.write(event)));
        for(Client c:clients.values())if(c.match.equals(match)&&c.socket.isOpen())c.offer(outbound);
    }
    private void close(Client c,CloseStatus status){clients.remove(c.socket.getId());try{c.socket.close(status);}catch(Exception ignored){}}
    @Override public void afterConnectionClosed(WebSocketSession session,CloseStatus status){clients.remove(session.getId());}
    @Override public void handleTransportError(WebSocketSession session,Throwable exception){Client c=clients.get(session.getId());if(c!=null)close(c,CloseStatus.SERVER_ERROR);}
    @Override protected void handleTextMessage(WebSocketSession session,TextMessage message){/* read-only transport; mutations use authenticated REST */}
    @PreDestroy void shutdown(){clients.values().forEach(c->close(c,CloseStatus.GOING_AWAY));writers.shutdownNow();replays.shutdownNow();}
}
@Configuration
@EnableWebSocket
class SocketConfig implements WebSocketConfigurer {
    final LiveHub hub;final String[] origins;
    SocketConfig(LiveHub hub,@Value("${app.allowed-origins}") String origins){this.hub=hub;this.origins=Arrays.stream(origins.split(",")).map(String::trim).toArray(String[]::new);}
    @Override public void registerWebSocketHandlers(WebSocketHandlerRegistry registry){registry.addHandler(hub,"/ws").setAllowedOrigins(origins);}
}
