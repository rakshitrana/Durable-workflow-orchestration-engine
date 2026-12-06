package dev.durableflow.domain;

import java.util.Map;

public record CompletedStep(StepSpec step, Map<String, Object> result) {
    public CompletedStep {
        result = result == null ? Map.of() : Map.copyOf(result);
    }
}