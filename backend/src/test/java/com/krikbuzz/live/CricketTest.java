package com.krikbuzz.live;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class CricketTest {
 @Test void extrasAndLegalBalls(){
   var s=new Cricket.State();
   Cricket.deliver(s,1,Cricket.Outcome.WIDE,0);
   Cricket.deliver(s,2,Cricket.Outcome.NO_BALL,0);
   assertThat(s.runs).isEqualTo(2);assertThat(s.legalBalls).isZero();
   Cricket.deliver(s,3,Cricket.Outcome.WICKET,0); // free hit: no dismissal in the simplified simulator
   assertThat(s.wickets).isZero();assertThat(s.legalBalls).isEqualTo(1);
   for(int i=4;i<=8;i++)Cricket.deliver(s,i,Cricket.Outcome.ONE,0);
   assertThat(s.score().get("overs")).isEqualTo("1.0");assertThat(s.runs).isEqualTo(7);
   assertThat(s.rate()).isEqualTo(7.0);assertThat(s.overStarted).isFalse();
 }
 @Test void predictionsBuckets(){assertThat(Cricket.points("0-5",5)).isEqualTo(10);assertThat(Cricket.points("0-5",6)).isEqualTo(3);assertThat(Cricket.points("0-5",11)).isZero();assertThat(Cricket.points("6-10",11)).isEqualTo(3);}
 @Test void inningsAndChase(){
   var s=new Cricket.State();for(int i=1;i<=30;i++)Cricket.deliver(s,i,Cricket.Outcome.ONE,0);
   assertThat(s.ended).isTrue();assertThat(s.runs).isEqualTo(30);
   var chase=s.nextInnings();assertThat(chase.target).isEqualTo(31);
   for(int i=31;i<=35;i++)Cricket.deliver(chase,i,Cricket.Outcome.SIX,0);
   Cricket.deliver(chase,36,Cricket.Outcome.ONE,0);
   assertThat(chase.ended).isTrue();assertThat(chase.result).contains("won by 10 wickets");
   assertThat(chase.nextInnings().cycle).isEqualTo(2);
 }
}
