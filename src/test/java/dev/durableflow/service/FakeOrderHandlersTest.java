package dev.durableflow.service;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FakeOrderHandlersTest {
    @Test
    void inventoryPaymentShipmentAndNotificationAdvanceAnOrder() throws Exception {
        Map<String, Object> context = new HashMap<>();
        assertTrue(new FakeInventoryHandler().execute(
                Map.of("sku", "SKU-1", "quantity", 2), context, "order-1").containsKey("sku"));
        assertTrue(new FakePaymentHandler().execute(
                Map.of("amount", 5000, "currency", "USD"), context, "order-1").containsKey("amount"));
        assertTrue(new FakeShipmentHandler().execute(
                Map.of("address", "1 Test Way"), context, "order-1").containsKey("address"));
        assertTrue(new FakeNotificationHandler().execute(
                Map.of("recipient", "customer@example.com"), context, "order-1").containsKey("recipient"));

        assertEquals(true, context.get("inventoryReserved"));
        assertEquals(true, context.get("paymentCaptured"));
        assertEquals(true, context.get("shipmentScheduled"));
        assertEquals(true, context.get("notificationSent"));
    }

    @Test
    void inventoryPaymentAndShipmentCompensationsReverseOrderState() throws Exception {
        Map<String, Object> context = new HashMap<>();
        context.put("inventoryReserved", true);
        context.put("paymentCaptured", true);
        context.put("shipmentScheduled", true);

        new CancelShipmentHandler().execute(Map.of(), context, "order-1");
        new RefundPaymentHandler().execute(Map.of(), context, "order-1");
        new ReleaseInventoryHandler().execute(Map.of(), context, "order-1");

        assertFalse((Boolean) context.get("inventoryReserved"));
        assertFalse((Boolean) context.get("paymentCaptured"));
        assertFalse((Boolean) context.get("shipmentScheduled"));
    }
}
