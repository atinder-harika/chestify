package dev.atinder.chestify.gateway;

import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class GatewayApplication {
    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(GatewayApplication.class);
        // Export spans only when a collector is configured, otherwise the exporter just logs errors.
        app.setDefaultProperties(Map.of("management.otlp.tracing.export.enabled",
                String.valueOf(System.getenv("OTEL_EXPORTER_OTLP_ENDPOINT") != null)));
        app.run(args);
    }
}
