package dev.durableflow.service;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SetValueStepHandlerTest {
    private final SetValueStepHandler handler = new SetValueStepHandler();

    @Test
    void writesValueIntoWorkflowContext() throws Exception {
        Map<String, Object> context = new HashMap<>();

        handler.execute(Map.of("key", "orderId", "value", "o-123"), context, "wf:step");

        assertEquals("o-123", context.get("orderId"));
    }

    @Test
    void requiresAContextKey() {
        assertThrows(IllegalArgumentException.class, () -> handler.execute(Map.of(), new HashMap<>(), "wf:step"));
    }
}