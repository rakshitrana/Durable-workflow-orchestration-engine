package dev.durableflow.service;

import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class SetValueStepHandler implements StepHandler {
    @Override
    public String type() {
        return "set_value";
    }

    @Override
    public Map<String, Object> execute(Map<String, Object> input, Map<String, Object> context, String idempotencyKey) {
        Object key = input.get("key");
        if (!(key instanceof String contextKey) || contextKey.isBlank()) {
            throw new IllegalArgumentException("set_value requires a non-blank 'key'");
        }
        Object value = input.get("value");
        context.put(contextKey, value);
        return Map.of("key", contextKey, "value", value == null ? "" : value);
    }
}