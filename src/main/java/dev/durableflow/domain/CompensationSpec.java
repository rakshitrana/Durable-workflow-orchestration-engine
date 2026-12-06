package dev.durableflow.domain;

import jakarta.validation.constraints.NotBlank;

import java.util.Map;

public record CompensationSpec(@NotBlank String type, Map<String, Object> input) {
    public CompensationSpec {
        input = input == null ? Map.of() : Map.copyOf(input);
    }
}