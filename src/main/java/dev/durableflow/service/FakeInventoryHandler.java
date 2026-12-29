package dev.durableflow.service;

import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class FakeInventoryHandler implements StepHandler {
    @Override
    public String type() {
        return "reserve_inventory";
    }

    @Override
    public Map<String, Object> execute(Map<String, Object> input, Map<String, Object> context, String idempotencyKey) {
        Object sku = input.get("sku");
        Object quantity = input.get("quantity");
        if (sku == null || quantity == null) {
            throw new IllegalArgumentException("reserve_inventory requires sku and quantity");
        }
        context.put("inventoryReserved", true);
        return Map.of("sku", sku, "quantity", quantity, "idempotencyKey", idempotencyKey);
    }
}
