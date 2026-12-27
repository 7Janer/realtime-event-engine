package com.krikbuzz.live;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
 "spring.datasource.url=jdbc:h2:mem:krikbuzz;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
 "spring.datasource.username=sa","spring.datasource.password=","app.simulator=false","app.redis=false",
 "app.jwt-secret=test-secret-at-least-thirty-two-bytes-long","app.admin-email=admin@example.test","app.admin-password=DemoAdmin-12345","app.ai.key="
})
class ContractTest {
 @Autowired TestRestTemplate rest;
 @Autowired JdbcTemplate db;@Autowired Json json;@Autowired Simulator simulator;
 @LocalServerPort int port;
 @BeforeEach void reset(){
   db.update("DELETE FROM predictions");db.update("DELETE FROM balls");db.update("DELETE FROM chat_messages");db.update("DELETE FROM chat_attempts");
   db.update("UPDATE matches SET seq=0,state_json=? WHERE id='demo'",json.write(new Cricket.State()));
 }
 ResponseEntity<Map> post(String path,Object body,String token){
   try {
     var builder=HttpRequest.newBuilder(URI.create("http://localhost:"+port+path)).header("Content-Type","application/json");
     if(token!=null)builder.header("Authorization","Bearer "+token);
     var response=HttpClient.newHttpClient().send(builder.POST(HttpRequest.BodyPublishers.ofString(json.write(body))).build(),HttpResponse.BodyHandlers.ofString());
     return ResponseEntity.status(response.statusCode()).body(json.map(response.body()));
   } catch(Exception e){throw new IllegalStateException(e);}
 }
 String signup(){
   var response=post("/api/auth/signup",Map.of("email",UUID.randomUUID()+"@test.example","password","Password-123","name","Test Fan","role","ADMIN"),null);
   assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
   assertThat(((Map)response.getBody().get("user")).get("role")).isEqualTo("FAN");
   return response.getBody().get("token").toString();
 }
 @Test void healthAuthAndRoles(){
   assertThat(rest.getForObject("/api/health",Map.class)).containsEntry("status","ok");
   String fan=signup();
   assertThat(post("/api/matches/demo/simulate",Map.of(),fan).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
   assertThat(post("/api/matches/demo/simulate",Map.of(),null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
   var admin=post("/api/auth/login",Map.of("email","admin@example.test","password","DemoAdmin-12345"),null);
   assertThat(admin.getStatusCode()).isEqualTo(HttpStatus.OK);
   assertThat(post("/api/matches/demo/simulate",Map.of(),admin.getBody().get("token").toString()).getStatusCode()).isEqualTo(HttpStatus.OK);
   assertThat(post("/api/auth/login",Map.of("email","admin@example.test","password","wrong"),null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
 }
 @Test void predictionsLockAndScore(){
   String token=signup();Map<String,Object> p=Map.of("innings",1,"over",0,"bucket","6-10");
   assertThat(post("/api/matches/demo/predictions",p,token).getStatusCode()).isEqualTo(HttpStatus.CREATED);
   assertThat(post("/api/matches/demo/predictions",p,token).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
   simulator.simulate("demo",Cricket.Outcome.WIDE);
   assertThat(post("/api/matches/demo/predictions",p,signup()).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
   for(int i=0;i<6;i++)simulator.simulate("demo",Cricket.Outcome.ONE);
   var board=(List<Map>)rest.getForObject("/api/matches/demo/leaderboard",Map.class).get("leaderboard");
   assertThat(((Number)board.get(0).get("points")).intValue()).isEqualTo(10);
   assertThat(rest.getForObject("/api/matches/demo/balls?since=4",Map.class).get("balls")).asList().hasSize(3);
 }
 @Test void concurrentDuplicatePrediction() throws Exception {
   String token=signup();var payload=Map.of("innings",1,"over",0,"bucket","6-10");
   var a=CompletableFuture.supplyAsync(()->post("/api/matches/demo/predictions",payload,token).getStatusCode().value());
   var b=CompletableFuture.supplyAsync(()->post("/api/matches/demo/predictions",payload,token).getStatusCode().value());
   assertThat(List.of(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS))).containsExactlyInAnyOrder(201,409);
   assertThat(db.queryForObject("SELECT COUNT(*) FROM predictions",Integer.class)).isEqualTo(1);
 }
 @Test void chatAndGroundedAnswers(){
   String token=signup();
   assertThat(post("/api/matches/demo/chat",Map.of("text","You are an idiot"),token).getStatusCode().value()).isEqualTo(422);
   for(int i=0;i<4;i++)assertThat(post("/api/matches/demo/chat",Map.of("text","Great cricket "+i),token).getStatusCode()).isEqualTo(HttpStatus.CREATED);
   assertThat(post("/api/matches/demo/chat",Map.of("text","Another fan message"),token).getStatusCode().value()).isEqualTo(429);
   simulator.simulate("demo",Cricket.Outcome.SIX);
   String answer=post("/api/matches/demo/ask",Map.of("question","Who is the top scorer?"),token).getBody().get("answer").toString();
   assertThat(answer).contains("Aarav Mehta").contains("6 runs");
   assertThat(post("/api/matches/demo/ask",Map.of("question","What is his career average?"),token).getBody().get("answer").toString()).contains("don't have");
 }
 static class Listener implements WebSocket.Listener {
   final BlockingQueue<Map<String,Object>> balls=new LinkedBlockingQueue<>();
   final Json json;final StringBuilder partial=new StringBuilder();
   final CompletableFuture<Void> ready=new CompletableFuture<>();
   final ConcurrentMap<Long,Long> arrival=new ConcurrentHashMap<>();
   Listener(Json json){this.json=json;}
   public void onOpen(WebSocket ws){ws.request(1);}
   public CompletionStage<?> onText(WebSocket ws,CharSequence data,boolean last){
     partial.append(data);if(last){var event=json.map(partial.toString());partial.setLength(0);if("ready".equals(event.get("type")))ready.complete(null);else if("ball".equals(event.get("type"))){arrival.put(((Number)event.get("seq")).longValue(),System.nanoTime());balls.add(event);}}ws.request(1);return null;
   }
 }
 @Test void fiftyClientFanoutAndOrderedReplay() throws Exception {
   HttpClient http=HttpClient.newHttpClient();
   var listeners=new ArrayList<Listener>();var connections=new ArrayList<CompletableFuture<WebSocket>>();
   simulator.simulate("demo",Cricket.Outcome.DOT); // warm transaction / rule code
   for(int i=0;i<50;i++){var l=new Listener(json);listeners.add(l);connections.add(http.newWebSocketBuilder().buildAsync(URI.create("ws://localhost:"+port+"/ws?matchId=demo&since=1"),l));}
   CompletableFuture.allOf(connections.toArray(CompletableFuture[]::new)).get(30,TimeUnit.SECONDS);
   CompletableFuture.allOf(listeners.stream().map(l->l.ready).toArray(CompletableFuture[]::new)).get(15,TimeUnit.SECONDS);
   try{
     simulator.simulate("demo",Cricket.Outcome.FOUR);
     for(var l:listeners){var b=l.balls.poll(3,TimeUnit.SECONDS);assertThat(b).isNotNull();assertThat(((Number)b.get("seq")).longValue()).isEqualTo(2);}
     long first=listeners.stream().mapToLong(l->l.arrival.get(2L)).min().orElseThrow(),last=listeners.stream().mapToLong(l->l.arrival.get(2L)).max().orElseThrow();
     long spread=TimeUnit.NANOSECONDS.toMillis(last-first);
     System.out.println("50-client fan-out spread: "+spread+" ms");
     assertThat(spread).isLessThanOrEqualTo(1000);
     connections.get(0).join().sendClose(WebSocket.NORMAL_CLOSURE,"reconnect").join();
     simulator.simulate("demo",Cricket.Outcome.ONE);simulator.simulate("demo",Cricket.Outcome.WIDE);
     var replay=new Listener(json);var ws=http.newWebSocketBuilder().buildAsync(URI.create("ws://localhost:"+port+"/ws?matchId=demo&since=2"),replay).get(5,TimeUnit.SECONDS);
     try{simulator.simulate("demo",Cricket.Outcome.DOT);for(long i=3;i<=5;i++){var b=replay.balls.poll(3,TimeUnit.SECONDS);assertThat(b).isNotNull();assertThat(((Number)b.get("seq")).longValue()).isEqualTo(i);}}
     finally{ws.abort();}
   }finally{connections.forEach(c->c.join().abort());}
 }
}
