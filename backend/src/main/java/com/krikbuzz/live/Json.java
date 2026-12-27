package com.krikbuzz.live;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class Json {
    private final ObjectMapper mapper;
    Json(ObjectMapper mapper) { this.mapper = mapper; }
    String write(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (Exception e) { throw new IllegalStateException("JSON serialization failed", e); }
    }
    <T> T read(String value, Class<T> type) {
        try { return mapper.readValue(value, type); }
        catch (Exception e) { throw new IllegalStateException("JSON parse failed", e); }
    }
    Map<String,Object> map(String value) {
        try { return mapper.readValue(value, new TypeReference<Map<String,Object>>() {}); }
        catch (Exception e) { throw new IllegalStateException("JSON parse failed", e); }
    }
}
