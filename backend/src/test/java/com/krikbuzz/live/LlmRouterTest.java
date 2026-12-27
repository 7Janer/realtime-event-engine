package com.krikbuzz.live;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.assertj.core.api.Assertions.*;

class LlmRouterTest {
 @Test void failoverCooldownStrictOutputsAndTerminalBlock() throws Exception {
   Json json=new Json(new ObjectMapper());
   var primaryStatus=new AtomicInteger(429);
   var primaryResult=new AtomicReference<>("BLOCK");
   var fallbackResult=new AtomicReference<>("SAFE");
   var primaryCalls=new AtomicInteger();
   var fallbackCalls=new AtomicInteger();
   var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
   server.createContext("/p/chat/completions",exchange->{
     primaryCalls.incrementAndGet();
     try{exchange.getRequestBody().readAllBytes();byte[] body=json.write(Map.of("choices",List.of(Map.of("message",Map.of("content",primaryResult.get()))))).getBytes(StandardCharsets.UTF_8);
       exchange.sendResponseHeaders(primaryStatus.get(),body.length);exchange.getResponseBody().write(body);
     }finally{exchange.close();}
   });
   server.createContext("/f/chat/completions",exchange->{
     fallbackCalls.incrementAndGet();
     try{exchange.getRequestBody().readAllBytes();byte[] body=json.write(Map.of("choices",List.of(Map.of("message",Map.of("content",fallbackResult.get()))))).getBytes(StandardCharsets.UTF_8);
       exchange.sendResponseHeaders(200,body.length);exchange.getResponseBody().write(body);
     }finally{exchange.close();}
   });
   server.start();
   String base="http://127.0.0.1:"+server.getAddress().getPort();
   var env=new MockEnvironment().withProperty("LLM_PROVIDERS","groq,gemini,openrouter")
       .withProperty("GROQ_API_KEY","fixture-p").withProperty("GROQ_BASE_URL",base+"/p")
       .withProperty("OPENROUTER_API_KEY","fixture-f").withProperty("OPENROUTER_BASE_URL",base+"/f");
   Ai ai=new Ai(json,null,LlmRouter.configured(json,env,"","",""));
   try{
     assertThat(ai.safe("Great match")).isTrue(); // 429 → fallback; missing Gemini skipped
     assertThat(primaryCalls.get()).isEqualTo(1);assertThat(fallbackCalls.get()).isEqualTo(1);
     assertThat(ai.safe("Another message")).isTrue(); // primary cooldown
     assertThat(primaryCalls.get()).isEqualTo(1);
     primaryStatus.set(200);
     var uncached=new Ai(json,null,LlmRouter.configured(json,env,"","",""));
     try{
       int last=fallbackCalls.get();
       assertThat(uncached.safe("Model blocks this")).isFalse(); // BLOCK must be terminal
       assertThat(fallbackCalls.get()).isEqualTo(last);
       primaryResult.set("not a valid decision");
       assertThat(uncached.safe("Fallback handles malformed output")).isTrue();
       assertThat(fallbackCalls.get()).isEqualTo(last+1);
       fallbackResult.set("invalid");
       assertThat(uncached.safe("All providers return invalid decisions")).isFalse();
     }finally{uncached.shutdown();}
   }finally{ai.shutdown();server.stop(0);}
 }
}
