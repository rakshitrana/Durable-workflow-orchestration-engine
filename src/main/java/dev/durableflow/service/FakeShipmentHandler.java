package dev.durableflow.service;

import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class FakeShipmentHandler implements StepHandler {
    @Override
    public String type() {
        return "schedule_shipment";
    }

    @Override
    public Map<String, Object> execute(Map<String, Object> input, Map<String, Object> context, String idempotencyKey) {
        Object address = input.get("address");
        if (address == null) {
            throw new IllegalArgumentException("schedule_shipment requires address");
        }
        context.put("shipmentScheduled", true);
        return Map.of("address", address, "idempotencyKey", idempotencyKey);
    }
}
