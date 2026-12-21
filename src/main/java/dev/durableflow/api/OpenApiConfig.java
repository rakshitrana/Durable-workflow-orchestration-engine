package dev.durableflow.api;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Contact;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.info.License;
import org.springframework.context.annotation.Configuration;

@Configuration
@OpenAPIDefinition(
        info = @Info(
                title = "DurableFlow Workflow Engine API",
                version = "1.0",
                description = "REST API for durable workflow creation, execution status, lifecycle events, and dashboard metrics.",
                contact = @Contact(name = "DurableFlow"),
                license = @License(name = "Local project")))
public class OpenApiConfig {
}
