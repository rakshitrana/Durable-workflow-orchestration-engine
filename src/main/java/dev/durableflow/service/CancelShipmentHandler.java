package dev.durableflow.service;

import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class CancelShipmentHandler implements StepHandler {
    @Override
    public String type() {
        return "cancel_shipment";
    }

    @Override
    public Map<String, Object> execute(Map<String, Object> input, Map<String, Object> context, String idempotencyKey) {
        context.put("shipmentScheduled", false);
        return Map.of("cancelled", true, "idempotencyKey", idempotencyKey);
    }
}
