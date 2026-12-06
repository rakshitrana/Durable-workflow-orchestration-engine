package dev.durableflow.domain;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

public record WorkflowRequest(
        @NotBlank @Size(max = 100) String name,
        @NotEmpty @Size(max = 100) List<@Valid StepSpec> steps,
        Map<String, Object> context) {

    public WorkflowRequest {
        steps = steps == null ? List.of() : List.copyOf(steps);
        context = context == null ? Map.of() : Map.copyOf(context);
    }
}