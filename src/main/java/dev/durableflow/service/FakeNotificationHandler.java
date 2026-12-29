package dev.durableflow.service;

import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class FakeNotificationHandler implements StepHandler {
    @Override
    public String type() {
        return "send_notification";
    }

    @Override
    public Map<String, Object> execute(Map<String, Object> input, Map<String, Object> context, String idempotencyKey) {
        Object recipient = input.get("recipient");
        if (recipient == null) {
            throw new IllegalArgumentException("send_notification requires recipient");
        }
        context.put("notificationSent", true);
        return Map.of("recipient", recipient, "idempotencyKey", idempotencyKey);
    }
}
