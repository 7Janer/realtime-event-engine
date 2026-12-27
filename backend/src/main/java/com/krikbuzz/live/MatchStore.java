package com.krikbuzz.live;

import java.util.*;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class MatchStore {
    record Row(long seq,Cricket.State state) {}
    record Generated(Map<String,Object> ball,boolean boardChanged,List<String> highlights) {}
    final JdbcTemplate db;
    final Json json;
    MatchStore(JdbcTemplate db,Json json){this.db=db;this.json=json;}
    @Bean ApplicationRunner demoSeed(){return args->{
        // Idempotent across replica startups; do not reset existing sequence.
        if(db.queryForObject("SELECT COUNT(*) FROM matches WHERE id='demo'",Integer.class)==0)
            try{db.update("INSERT INTO matches(id,seq,state_json) VALUES('demo',0,?)",json.write(new Cricket.State()));}
            catch(DuplicateKeyException ignored){}
    };}
    Row row(String id,boolean lock){
        return db.query("SELECT seq,state_json FROM matches WHERE id=?"+(lock?" FOR UPDATE":""),(r,i)->new Row(r.getLong(1),json.read(r.getString(2),Cricket.State.class)),id).stream().findFirst().orElseThrow(ApiError::missing);
    }
    Map<String,Object> match(String id){
        Row r=row(id,false);
        var m=new LinkedHashMap<String,Object>();m.put("id",id);m.put("name","City League • Demo");m.put("status","live");m.put("teams",Cricket.TEAMS);m.put("seq",r.seq);m.put("score",r.state.score());return m;
    }
    List<Map<String,Object>> balls(String id,long since){
        row(id,false);
        return db.query("SELECT payload,commentary FROM balls WHERE match_id=? AND seq>? ORDER BY seq",(r,i)->{
            Map<String,Object> b=json.map(r.getString(1));b.put("commentary",r.getString(2));return b;
        },id,since);
    }
    List<Map<String,Object>> currentBalls(String id,int cycle){
        return db.query("SELECT payload,commentary FROM balls WHERE match_id=? AND cycle=? ORDER BY seq",(r,i)->{var b=json.map(r.getString(1));b.put("commentary",r.getString(2));return b;},id,cycle);
    }
    @Transactional
    Generated generate(String id,Cricket.Outcome outcome){
        Row r=row(id,true);
        Cricket.State s=r.state;
        if(s.ended) s=s.nextInnings();
        long seq=r.seq+1,now=System.currentTimeMillis();
        Cricket.Delivery d=Cricket.deliver(s,seq,outcome,now);
        var b=d.event();
        if(d.inningsComplete()) b.put("highlights",Cricket.highlights(s));
        db.update("INSERT INTO balls(match_id,seq,cycle,innings,over_no,payload,commentary,created_at) VALUES(?,?,?,?,?,?,?,?)",id,seq,s.cycle,s.innings,b.get("over"),json.write(b),b.get("commentary"),now);
        db.update("UPDATE matches SET seq=?,state_json=? WHERE id=?",seq,json.write(s),id);
        boolean changed=false;
        if(d.overComplete()){
            int actual=d.overRuns()<=5?0:d.overRuns()<=10?1:2;
            changed=db.update("UPDATE predictions SET status='SCORED',points=CASE WHEN ABS((CASE bucket WHEN '0-5' THEN 0 WHEN '6-10' THEN 1 ELSE 2 END)-?)=0 THEN 10 WHEN ABS((CASE bucket WHEN '0-5' THEN 0 WHEN '6-10' THEN 1 ELSE 2 END)-?)=1 THEN 3 ELSE 0 END WHERE match_id=? AND cycle=? AND innings=? AND over_no=? AND status='PENDING'",actual,actual,id,s.cycle,s.innings,b.get("over"))>0;
        }
        if(d.inningsComplete()){
            changed|=db.update("UPDATE predictions SET status='VOID',points=0 WHERE match_id=? AND cycle=? AND innings=? AND status='PENDING'",id,s.cycle,s.innings)>0;
        }
        return new Generated(b,changed,d.inningsComplete()?Cricket.highlights(s):List.of());
    }
    @Transactional
    Map<String,Object> predict(String id,Auth.User user,int innings,int over,String bucket,Integer cycle){
        Cricket.bucketIndex(bucket);
        Row r=row(id,true);
        Map<String,Object> target=r.state.predictionTarget();
        int expectedCycle=(Integer)target.get("cycle");
        if(innings!=(Integer)target.get("innings")||over!=(Integer)target.get("over")||(cycle!=null&&cycle!=expectedCycle))
            throw ApiError.conflict("Prediction is locked or not for the next over");
        String key=UUID.randomUUID().toString();
        try{db.update("INSERT INTO predictions(id,user_id,match_id,cycle,innings,over_no,bucket,created_at) VALUES(?,?,?,?,?,?,?,?)",key,user.id(),id,expectedCycle,innings,over,bucket,System.currentTimeMillis());}
        catch(DuplicateKeyException e){throw ApiError.conflict("You already predicted this over");}
        return Map.of("id",key,"cycle",expectedCycle,"innings",innings,"over",over,"bucket",bucket,"status","PENDING");
    }
    List<Map<String,Object>> leaderboard(String id){
        row(id,false);
        return db.query("SELECT u.id,u.name,COALESCE(SUM(p.points),0) points,COUNT(CASE WHEN p.status='SCORED' THEN 1 END) scored,COUNT(CASE WHEN p.points=10 THEN 1 END) correct FROM predictions p JOIN users u ON u.id=p.user_id WHERE p.match_id=? GROUP BY u.id,u.name ORDER BY points DESC,correct DESC,u.id ASC LIMIT 100",(r,i)->Map.of("rank",i+1,"userId",r.getString(1),"name",r.getString(2),"points",r.getLong(3),"predictions",r.getLong(4),"correct",r.getLong(5)),id);
    }
    List<Map<String,Object>> myPredictions(String id,Auth.User u){
        row(id,false);
        return db.query("SELECT id,cycle,innings,over_no,bucket,points,status FROM predictions WHERE match_id=? AND user_id=? ORDER BY cycle DESC,innings DESC,over_no DESC LIMIT 30",(r,i)->{
            var m=new LinkedHashMap<String,Object>();m.put("id",r.getString(1));m.put("cycle",r.getInt(2));m.put("innings",r.getInt(3));m.put("over",r.getInt(4));m.put("bucket",r.getString(5));m.put("points",r.getObject(6));m.put("status",r.getString(7));return m;
        },id,u.id());
    }
    void commentary(String id,long seq,String value){db.update("UPDATE balls SET commentary=? WHERE match_id=? AND seq=?",value,id,seq);}
}
