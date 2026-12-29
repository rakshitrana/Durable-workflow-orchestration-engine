package dev.durableflow.service;

import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class RefundPaymentHandler implements StepHandler {
    @Override
    public String type() {
        return "refund_payment";
    }

    @Override
    public Map<String, Object> execute(Map<String, Object> input, Map<String, Object> context, String idempotencyKey) {
        context.put("paymentCaptured", false);
        return Map.of("refunded", true, "idempotencyKey", idempotencyKey);
    }
}
