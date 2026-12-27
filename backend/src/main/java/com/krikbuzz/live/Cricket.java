package com.krikbuzz.live;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Pure deterministic cricket rules; randomness is supplied by the simulator. */
final class Cricket {
    static final int OVERS=5, MAX_BALLS=6*OVERS;
    static final String[] TEAMS={"Bengaluru Blazers","Mumbai Mavericks"};
    static final String[][] PLAYERS={
        {"Aarav Mehta","Rohan Iyer","Dev Patel","Kabir Rao","Ishaan Shah","Vihaan Das","Arjun Nair","Neel Verma","Samar Singh","Aditya Joshi","Kunal Bhat"},
        {"Reyansh Kulkarni","Dhruv Sharma","Ayaan Desai","Vivaan Kapoor","Nikhil Sethi","Siddharth Jain","Rishabh Sinha","Manav Roy","Rahul Menon","Pranav Bedi","Yash Thakur"}
    };
    enum Outcome {
        DOT(0,0,false,true), ONE(1,0,false,true), TWO(2,0,false,true), THREE(3,0,false,true),
        FOUR(4,0,false,true), SIX(6,0,false,true), WICKET(0,0,true,true),
        WIDE(0,1,false,false), NO_BALL(0,1,false,false);
        final int bat,extra; final boolean wicket,legal;
        Outcome(int bat,int extra,boolean wicket,boolean legal){this.bat=bat;this.extra=extra;this.wicket=wicket;this.legal=legal;}
    }
    static final class State {
        public int cycle=1,innings=1,runs=0,wickets=0,legalBalls=0,overRuns=0;
        public boolean overStarted=false,ended=false,freeHit=false;
        public int striker=0,nonStriker=1,nextBatter=2,target=0,firstInningsRuns=0;
        public int[] batterRuns=new int[11],batterBalls=new int[11];
        public boolean[] dismissed=new boolean[11];
        public String result="";
        int team(){return innings-1;}
        String batting(){return TEAMS[team()];}
        String bowling(){return TEAMS[1-team()];}
        String strikerName(){return PLAYERS[team()][striker];}
        String currentBowler(){return PLAYERS[1-team()][10-(legalBalls/6)%5];}
        double rate(){return legalBalls==0?0:round(runs*6.0/legalBalls);}
        Map<String,Object> score(){
            Map<String,Object> m=new LinkedHashMap<>();
            m.put("cycle",cycle);m.put("innings",innings);m.put("battingTeam",batting());m.put("bowlingTeam",bowling());
            m.put("runs",runs);m.put("wickets",wickets);m.put("legalBalls",legalBalls);m.put("overs",legalBalls/6+"."+legalBalls%6);
            m.put("runRate",rate());m.put("maxOvers",OVERS);m.put("target",target);m.put("firstInningsRuns",firstInningsRuns);
            m.put("inningsEnded",ended);m.put("matchEnded",ended&&innings==2);m.put("result",result);
            m.put("striker",strikerName());m.put("nonStriker",PLAYERS[team()][nonStriker]);
            List<Map<String,Object>> batters=new ArrayList<>();
            for(int i=0;i<Math.min(nextBatter,11);i++) batters.add(Map.of("name",PLAYERS[team()][i],"runs",batterRuns[i],"balls",batterBalls[i],"dismissed",dismissed[i],"striker",!ended&&striker==i));
            m.put("batters",batters);
            m.put("nextPrediction",predictionTarget());
            return m;
        }
        Map<String,Object> predictionTarget(){
            if(ended) return Map.of("cycle",innings==2?cycle+1:cycle,"innings",innings==2?1:2,"over",0);
            int next=legalBalls/6+(overStarted?1:0);
            if(next>=OVERS) return Map.of("cycle",innings==2?cycle+1:cycle,"innings",innings==2?1:2,"over",0);
            return Map.of("cycle",cycle,"innings",innings,"over",next);
        }
        State nextInnings(){
            State n=new State();
            if(innings==1){n.cycle=cycle;n.innings=2;n.firstInningsRuns=runs;n.target=runs+1;}
            else n.cycle=cycle+1;
            return n;
        }
    }
    record Delivery(Map<String,Object> event,boolean overComplete,boolean inningsComplete,int overRuns) {}
    static Delivery deliver(State s,long seq,Outcome out,long now){
        if(s.ended) throw new IllegalStateException("Innings already ended");
        if(s.freeHit&&out==Outcome.WICKET)out=Outcome.DOT;
        boolean wasFreeHit=s.freeHit;
        if(out==Outcome.NO_BALL)s.freeHit=true;else if(out.legal)s.freeHit=false;
        int over=s.legalBalls/6,ball=s.legalBalls%6+1;
        String batter=s.strikerName(),bowler=s.currentBowler();
        s.overStarted=true;
        int total=out.bat+out.extra;
        s.runs+=total;s.overRuns+=total;s.batterRuns[s.striker]+=out.bat;
        if(out.legal){s.legalBalls++;s.batterBalls[s.striker]++;}
        if(out.wicket){s.wickets++;s.dismissed[s.striker]=true;if(s.nextBatter<11)s.striker=s.nextBatter++;}
        if(out.bat%2==1) swap(s);
        boolean overComplete=out.legal&&s.legalBalls%6==0;
        int overRuns=s.overRuns;
        if(overComplete){s.overRuns=0;s.overStarted=false;swap(s);}
        s.ended=s.wickets>=10||s.legalBalls>=MAX_BALLS||(s.innings==2&&s.runs>=s.target);
        if(s.ended&&s.innings==2){
            s.result=s.runs>=s.target?s.batting()+" won by "+(10-s.wickets)+" wickets":
                s.runs==s.target-1?"Match tied":s.bowling()+" won by "+(s.target-1-s.runs)+" runs";
        }
        Map<String,Object> event=new LinkedHashMap<>();
        event.put("type","ball");event.put("matchId","demo");event.put("seq",seq);event.put("cycle",s.cycle);event.put("innings",s.innings);
        event.put("over",over);event.put("ball",ball);event.put("batter",batter);event.put("batsman",batter);event.put("bowler",bowler);
        event.put("runs",total);event.put("batterRuns",out.bat);event.put("extras",out.extra);event.put("extra",out==Outcome.WIDE?"wide":out==Outcome.NO_BALL?"no-ball":null);
        event.put("freeHit",wasFreeHit);event.put("legal",out.legal);event.put("wicket",out.wicket);event.put("outcome",out.name());event.put("timestamp",now);
        event.put("overComplete",overComplete);event.put("inningsComplete",s.ended);event.put("overRuns",overRuns);event.put("score",s.score());
        event.put("commentary",commentaryOptions(event).get(0));
        return new Delivery(event,overComplete,s.ended,overRuns);
    }
    static List<String> commentaryOptions(Map<String,Object> e){
        String a=(String)e.get("batter"),b=(String)e.get("bowler");
        return switch ((String)e.get("outcome")){
            case "WICKET"->List.of("WICKET! "+b+" dismisses "+a+".",a+" is out! A wicket for "+b+".");
            case "WIDE"->List.of("Wide from "+b+"; an extra run, no legal ball.",b+" concedes a wide. One extra.");
            case "NO_BALL"->List.of("No-ball from "+b+"; one extra run.",b+" delivers a no-ball. One extra.");
            case "DOT"->List.of("Dot ball. "+a+" scores no run.",b+" delivers a dot to "+a+".");
            case "FOUR"->List.of("FOUR! "+a+" adds four runs.",a+" takes four off "+b+".");
            case "SIX"->List.of("SIX! "+a+" adds six runs.",a+" takes six off "+b+".");
            default->List.of(a+" scores "+e.get("batterRuns")+" run"+(e.get("batterRuns").equals(1)?"":"s")+".",b+" concedes "+e.get("batterRuns")+" to "+a+".");
        };
    }
    static List<String> highlights(State s){
        int best=0;for(int i=1;i<11;i++)if(s.batterRuns[i]>s.batterRuns[best])best=i;
        return List.of(s.batting()+" finished on "+s.runs+"/"+s.wickets+" in "+s.legalBalls/6+"."+s.legalBalls%6+" overs.",
            PLAYERS[s.team()][best]+" led the innings with "+s.batterRuns[best]+" runs from "+s.batterBalls[best]+" legal balls.",
            s.result.isEmpty()?"Innings run rate: "+s.rate()+". Target: "+(s.runs+1)+".":s.result+".");
    }
    static void swap(State s){int t=s.striker;s.striker=s.nonStriker;s.nonStriker=t;}
    static double round(double n){return Math.round(n*100.0)/100.0;}
    static Outcome random(){
        int n=ThreadLocalRandom.current().nextInt(100);
        return n<27?Outcome.DOT:n<54?Outcome.ONE:n<66?Outcome.TWO:n<68?Outcome.THREE:n<80?Outcome.FOUR:n<87?Outcome.SIX:n<94?Outcome.WICKET:n<98?Outcome.WIDE:Outcome.NO_BALL;
    }
    static int bucketIndex(String bucket){return switch(bucket){case "0-5"->0;case "6-10"->1;case "11+"->2;default->throw ApiError.bad("Invalid bucket");};}
    static int points(String predicted,int runs){int d=Math.abs(bucketIndex(predicted)-(runs<=5?0:runs<=10?1:2));return d==0?10:d==1?3:0;}
}
