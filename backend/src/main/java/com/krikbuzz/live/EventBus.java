package com.krikbuzz.live;

import java.util.*;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.stereotype.Component;

@Component
class EventBus {
    static final String CHANNEL="krikbuzz.events";
    private final String node=UUID.randomUUID().toString();
    private final LiveHub hub;private final Json json;private final StringRedisTemplate redis;private final boolean enabled;
    EventBus(LiveHub hub,Json json,StringRedisTemplate redis,@Value("${app.redis}") boolean enabled){this.hub=hub;this.json=json;this.redis=redis;this.enabled=enabled;}
    void publish(String match,Map<String,Object> event){
        hub.deliver(match,event);
        if(enabled)try{redis.convertAndSend(CHANNEL,json.write(Map.of("node",node,"match",match,"event",event)));}
        catch(Exception e){LoggerFactory.getLogger(EventBus.class).warn("Redis publish failed; local fan-out remains available",e);}
    }
    @SuppressWarnings("unchecked") void receive(String value){
        Map<String,Object> envelope=json.map(value);
        if(!node.equals(envelope.get("node"))) hub.deliver((String)envelope.get("match"),(Map<String,Object>)envelope.get("event"));
    }
}
@Configuration
@ConditionalOnProperty(name="app.redis",havingValue="true")
class RedisEvents {
    @Bean RedisMessageListenerContainer listener(RedisConnectionFactory factory,EventBus bus){
        var c=new RedisMessageListenerContainer();c.setConnectionFactory(factory);
        c.addMessageListener((message,pattern)->bus.receive(new String(message.getBody(),java.nio.charset.StandardCharsets.UTF_8)),new ChannelTopic(EventBus.CHANNEL));
        return c;
    }
}
