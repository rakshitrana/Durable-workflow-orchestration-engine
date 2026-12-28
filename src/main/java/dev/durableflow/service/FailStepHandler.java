package dev.durableflow.service;

import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class FailStepHandler implements StepHandler {
    @Override
    public String type() {
        return "fail";
    }

    @Override
    public Map<String, Object> execute(Map<String, Object> input, Map<String, Object> context, String idempotencyKey) {
        String message = input.get("message") instanceof String value && !value.isBlank()
                ? value
                : "Configured demo failure";
        throw new IllegalStateException(message);
    }
}