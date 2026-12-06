package dev.durableflow.domain;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Map;

public record StepSpec(
        @NotBlank @Size(max = 100) String name,
        @NotBlank @Size(max = 100) String type,
        Map<String, Object> input,
        @Min(1) @Max(20) Integer maxAttempts,
        @Min(1) @Max(300000) Long initialBackoffMillis,
        @Valid CompensationSpec compensation) {

    public StepSpec {
        input = input == null ? Map.of() : Map.copyOf(input);
        maxAttempts = maxAttempts == null ? 3 : maxAttempts;
        initialBackoffMillis = initialBackoffMillis == null ? 500L : initialBackoffMillis;
    }
}