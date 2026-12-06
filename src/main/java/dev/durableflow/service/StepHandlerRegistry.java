package dev.durableflow.service;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class StepHandlerRegistry {
    private final Map<String, StepHandler> handlers;

    public StepHandlerRegistry(List<StepHandler> handlers) {
        this.handlers = handlers.stream().collect(Collectors.toUnmodifiableMap(StepHandler::type, Function.identity()));
    }

    public StepHandler require(String type) {
        StepHandler handler = handlers.get(type);
        if (handler == null) {
            throw new IllegalArgumentException("Unsupported step type: " + type);
        }
        return handler;
    }
}