package dev.durableflow.service;

import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class ReleaseInventoryHandler implements StepHandler {
    @Override
    public String type() {
        return "release_inventory";
    }

    @Override
    public Map<String, Object> execute(Map<String, Object> input, Map<String, Object> context, String idempotencyKey) {
        context.put("inventoryReserved", false);
        return Map.of("released", true, "idempotencyKey", idempotencyKey);
    }
}
