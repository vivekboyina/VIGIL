package com.vigil.health.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.boot.actuate.health.HealthComponent;
import org.springframework.boot.actuate.health.Status;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {
    private final String applicationName;
    private final HealthEndpoint health;

    public HealthController(@Value("${spring.application.name}") String applicationName, HealthEndpoint health) {
        this.applicationName = applicationName;
        this.health = health;
    }

    @GetMapping("/api/v1/health")
    public ResponseEntity<HealthResponse> health() {
        Status status = health.health().getStatus();
        HttpStatus httpStatus = Status.UP.equals(status) ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE;
        return ResponseEntity.status(httpStatus).body(new HealthResponse(applicationName, status.getCode()));
    }

    public record HealthResponse(String application, String status) {}

    @GetMapping("/api/v1/health/db")
    public ResponseEntity<DatabaseHealthResponse> databaseHealth() {
        HealthComponent database = health.healthForPath("db");
        boolean reachable = database != null && Status.UP.equals(database.getStatus());
        return ResponseEntity.status(reachable ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE)
                .body(new DatabaseHealthResponse(reachable ? "UP" : "DOWN"));
    }

    public record DatabaseHealthResponse(String status) {}
}
