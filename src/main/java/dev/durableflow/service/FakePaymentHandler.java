package dev.durableflow.service;

import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class FakePaymentHandler implements StepHandler {
    @Override
    public String type() {
        return "charge_payment";
    }

    @Override
    public Map<String, Object> execute(Map<String, Object> input, Map<String, Object> context, String idempotencyKey) {
        Object amount = input.get("amount");
        Object currency = input.get("currency");
        if (amount == null || currency == null) {
            throw new IllegalArgumentException("charge_payment requires amount and currency");
        }
        context.put("paymentCaptured", true);
        return Map.of("amount", amount, "currency", currency, "idempotencyKey", idempotencyKey);
    }
}
