package dev.durableflow.service;

import java.util.Map;

public interface StepHandler {
    String type();

    Map<String, Object> execute(Map<String, Object> input, Map<String, Object> context, String idempotencyKey) throws Exception;
}