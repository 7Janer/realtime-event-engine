package com.krikbuzz.live;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;

/** Ordered failover with bounded latency, per-provider cooldown and strict output validation. */
final class LlmRouter {
    static final class Provider {
        final String name,key,url,model;
        final AtomicLong blockedUntil=new AtomicLong(0);
        Provider(String name,String key,String url,String model){
            this.name=name;this.key=key.trim();this.url=url.trim().replaceAll("/+$","");this.model=model.trim();
            if(this.key.isEmpty()||this.model.isEmpty())throw new IllegalArgumentException("Missing key/model for "+name);
            URI uri=URI.create(this.url);
            if(!Set.of("http","https").contains(uri.getScheme())||uri.getHost()==null)throw new IllegalArgumentException("Invalid LLM URL for "+name);
        }
    }
    private final Json json;
    private final List<Provider> providers;
    private final int timeoutMs,totalMs,cooldownMs;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private static final org.slf4j.Logger LOG=LoggerFactory.getLogger(LlmRouter.class);
    LlmRouter(Json json,List<Provider> providers,int timeoutMs,int totalMs,int cooldownMs){
        this.json=json;this.providers=List.copyOf(providers);
        if(timeoutMs<100||totalMs<timeoutMs||cooldownMs<0)throw new IllegalArgumentException("Invalid LLM timeout/cooldown settings");
        this.timeoutMs=timeoutMs;this.totalMs=totalMs;this.cooldownMs=cooldownMs;
        LOG.info("LLM provider order: {}",providers.stream().map(p->p.name).toList());
    }
    static LlmRouter configured(Json json,Environment env,String legacyKey,String legacyUrl,String legacyModel){
        String order=env.getProperty("LLM_PROVIDERS","");
        List<Provider> configured=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        for(String input:order.split(",")){
            String name=input.trim().toLowerCase(Locale.ROOT);
            if(name.isEmpty()||!seen.add(name))continue;
            String prefix,base,model;
            switch(name){
                case "groq"->{prefix="GROQ";base="https://api.groq.com/openai/v1";model="llama-3.3-70b-versatile";}
                case "gemini"->{prefix="GEMINI";base="https://generativelanguage.googleapis.com/v1beta/openai";model="gemini-3.1-flash-lite";}
                case "openrouter"->{prefix="OPENROUTER";base="https://openrouter.ai/api/v1";model="openrouter/free";}
                case "custom"->{
                    if(!legacyKey.isBlank())configured.add(new Provider(name,legacyKey,legacyUrl,legacyModel));
                    continue;
                }
                default->throw new IllegalArgumentException("Unknown LLM provider: "+name);
            }
            String key=env.getProperty(prefix+"_API_KEY","");
            if(key.isBlank()){LOG.info("Skipping LLM provider {} (no API key configured)",name);continue;}
            configured.add(new Provider(name,key,nonblank(env.getProperty(prefix+"_BASE_URL"),base),nonblank(env.getProperty(prefix+"_MODEL"),model)));
        }
        // Preserve old one-provider configuration when no named provider has a key.
        if(configured.isEmpty()&&!legacyKey.isBlank())configured.add(new Provider("custom",legacyKey,legacyUrl,legacyModel));
        return new LlmRouter(json,configured,env.getProperty("LLM_TIMEOUT_MS",Integer.class,3500),
            env.getProperty("LLM_TOTAL_TIMEOUT_MS",Integer.class,9000),env.getProperty("LLM_COOLDOWN_MS",Integer.class,30000));
    }
    private static String nonblank(String value,String fallback){return value==null||value.isBlank()?fallback:value;}
    boolean enabled(){return !providers.isEmpty();}
    @SuppressWarnings("unchecked")
    Optional<String> complete(String instruction,String data,int maxTokens,Set<String> allowed){
        long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(totalMs);
        for(Provider p:providers){
            if(p.blockedUntil.get()>System.currentTimeMillis())continue;
            long remaining=TimeUnit.NANOSECONDS.toMillis(deadline-System.nanoTime());
            if(remaining<100)return Optional.empty();
            try{
                var body=new LinkedHashMap<String,Object>();
                body.put("model",p.model);body.put("temperature",0);body.put("max_tokens",Math.max(128,maxTokens));
                body.put("messages",List.of(Map.of("role","system","content",instruction),Map.of("role","user","content",data)));
                if(p.name.equals("gemini")&&p.model.startsWith("gemini-3.1-flash-lite"))body.put("reasoning_effort","minimal");
                if(p.name.equals("gemini")&&p.model.startsWith("gemini-2.5-flash-lite"))body.put("reasoning_effort","none");
                var req=HttpRequest.newBuilder(URI.create(p.url+"/chat/completions"))
                    .timeout(Duration.ofMillis(Math.min(timeoutMs,remaining)))
                    .header("Authorization","Bearer "+p.key).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.write(body))).build();
                var res=http.send(req,HttpResponse.BodyHandlers.ofString());
                if(res.statusCode()/100!=2){
                    long delay=cooldownMs;
                    if(res.statusCode()==429){
                        try{delay=Math.max(delay,Math.min(600000L,Long.parseLong(res.headers().firstValue("Retry-After").orElse("0"))*1000));}catch(NumberFormatException ignored){}
                    }
                    cooldown(p,delay);
                    LOG.warn("LLM provider {} returned HTTP {}; trying next provider",p.name,res.statusCode());
                    continue;
                }
                var choices=(List<Map<String,Object>>)json.map(res.body()).get("choices");
                Object output=((Map<String,Object>)choices.get(0).get("message")).get("content");
                if(!(output instanceof String text)||!allowed.contains(text.trim())){
                    LOG.debug("LLM provider {} returned invalid output; trying next provider",p.name);
                    continue;
                }
                LOG.debug("LLM provider {} served request",p.name);
                return Optional.of(text.trim());
            }catch(InterruptedException e){Thread.currentThread().interrupt();return Optional.empty();}
            catch(Exception e){cooldown(p,cooldownMs);LOG.warn("LLM provider {} unavailable ({}); trying next provider",p.name,e.getClass().getSimpleName());}
        }
        return Optional.empty();
    }
    private static void cooldown(Provider p,long delay){p.blockedUntil.accumulateAndGet(System.currentTimeMillis()+delay,Math::max);}
}
