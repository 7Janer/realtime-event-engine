package com.krikbuzz.live;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.slf4j.LoggerFactory;

@Service
class Simulator {
    private final MatchStore store;private final EventBus bus;private final Ai ai;private final boolean enabled;
    Simulator(MatchStore store,EventBus bus,Ai ai,@Value("${app.simulator}") boolean enabled){this.store=store;this.bus=bus;this.ai=ai;this.enabled=enabled;}
    Map<String,Object> simulate(String id,Cricket.Outcome outcome){
        // Transaction finishes before the first fan sees the event.
        var g=store.generate(id,outcome);
        bus.publish(id,g.ball());
        if(g.boardChanged())bus.publish(id,Map.of("type","leaderboard","leaderboard",store.leaderboard(id)));
        if(!g.highlights().isEmpty())bus.publish(id,Map.of("type","innings_summary","seq",g.ball().get("seq"),"highlights",g.highlights()));
        ai.generateCommentary(id,g,bus);
        return g.ball();
    }
    @Scheduled(initialDelay=3000,fixedRateString="${app.ball-interval}")
    void tick(){
        if(!enabled)return;
        try {simulate("demo",Cricket.random());}
        catch(Exception e){LoggerFactory.getLogger(Simulator.class).error("Simulator tick failed",e);}
    }
}
@Service
class Chat {
    private final JdbcTemplate db;
    Chat(JdbcTemplate db){this.db=db;}
    @Transactional
    void reserve(Auth.User user){
        // A user-row lock serializes attempts across concurrent requests and replicas.
        db.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE",String.class,user.id());
        long now=System.currentTimeMillis();
        db.update("DELETE FROM chat_attempts WHERE user_id=? AND created_at<=?",user.id(),now-10000);
        Integer count=db.queryForObject("SELECT COUNT(*) FROM chat_attempts WHERE user_id=?",Integer.class,user.id());
        if(count!=null&&count>=5)throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Five messages per 10 seconds. Try again shortly.");
        db.update("INSERT INTO chat_attempts(user_id,created_at) VALUES(?,?)",user.id(),now);
    }
    Map<String,Object> save(String id,Auth.User user,String text){
        String key=UUID.randomUUID().toString();long now=System.currentTimeMillis();
        db.update("INSERT INTO chat_messages(id,match_id,user_id,text,created_at) VALUES(?,?,?,?,?)",key,id,user.id(),text,now);
        return Map.of("id",key,"matchId",id,"userId",user.id(),"name",user.name(),"text",text,"timestamp",now);
    }
    List<Map<String,Object>> recent(String id){
        var result=db.query("SELECT c.id,c.user_id,u.name,c.text,c.created_at FROM chat_messages c JOIN users u ON c.user_id=u.id WHERE c.match_id=? ORDER BY c.created_at DESC,c.id DESC LIMIT 100",(r,i)->Map.<String,Object>of("id",r.getString(1),"matchId",id,"userId",r.getString(2),"name",r.getString(3),"text",r.getString(4),"timestamp",r.getLong(5)),id);
        Collections.reverse(result);return result;
    }
}
@RestController
@RequestMapping("/api")
class MatchApi {
    record Prediction(@NotNull @Min(1) @Max(2) Integer innings,@NotNull @Min(0) @Max(4) Integer over,@NotBlank @Pattern(regexp="0-5|6-10|11\\+") String bucket,@Min(1) Integer cycle) {}
    record ChatRequest(@NotBlank @Size(max=500) String text) {}
    record AskRequest(@NotBlank @Size(max=500) String question) {}
    final MatchStore store;final Simulator simulator;final Chat chat;final Ai ai;final EventBus bus;
    MatchApi(MatchStore store,Simulator simulator,Chat chat,Ai ai,EventBus bus){this.store=store;this.simulator=simulator;this.chat=chat;this.ai=ai;this.bus=bus;}
    @GetMapping("/health") Map<String,String> health(){return Map.of("status","ok");}
    @GetMapping("/matches") List<Map<String,Object>> matches(){return List.of(store.match("demo"));}
    @GetMapping("/matches/{id}") Map<String,Object> match(@PathVariable String id){return store.match(id);}
    @GetMapping("/matches/{id}/balls") Map<String,Object> balls(@PathVariable String id,@RequestParam(defaultValue="0") long since){
        if(since<0)throw ApiError.bad("since must be nonnegative");return Map.of("balls",store.balls(id,since));
    }
    @PostMapping("/matches/{id}/predictions") @ResponseStatus(HttpStatus.CREATED)
    Map<String,Object> predict(@PathVariable String id,@AuthenticationPrincipal Auth.User user,@Valid @RequestBody Prediction p){return store.predict(id,user,p.innings,p.over,p.bucket,p.cycle);}
    @GetMapping("/matches/{id}/predictions/me") Map<String,Object> mine(@PathVariable String id,@AuthenticationPrincipal Auth.User user){
        if(user==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Authentication required");
        return Map.of("predictions",store.myPredictions(id,user));
    }
    @GetMapping("/matches/{id}/leaderboard") Map<String,Object> leaderboard(@PathVariable String id){return Map.of("leaderboard",store.leaderboard(id));}
    @GetMapping("/matches/{id}/chat") Map<String,Object> chat(@PathVariable String id){store.row(id,false);return Map.of("messages",chat.recent(id));}
    @PostMapping("/matches/{id}/chat") @ResponseStatus(HttpStatus.CREATED)
    Map<String,Object> chat(@PathVariable String id,@AuthenticationPrincipal Auth.User user,@Valid @RequestBody ChatRequest body){
        store.row(id,false);chat.reserve(user);
        String text=body.text.trim();
        if(!ai.safe(text))throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,"Message could not pass moderation. Please keep chat respectful.");
        var msg=chat.save(id,user,text);bus.publish(id,Map.of("type","chat","message",msg));return msg;
    }
    @PostMapping("/matches/{id}/ask") Map<String,Object> ask(@PathVariable String id,@Valid @RequestBody AskRequest body){return Map.of("answer",ai.ask(id,body.question));}
    @PostMapping("/matches/{id}/simulate")
    Map<String,Object> simulate(@PathVariable String id){return simulator.simulate(id,Cricket.random());}
}
