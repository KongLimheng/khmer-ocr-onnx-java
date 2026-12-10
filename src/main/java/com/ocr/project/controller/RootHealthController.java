package com.ocr.project.controller;

import com.ocr.project.service.OcrModelsHealthIndicator;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Root health endpoint for load balancers and platforms that probe {@code /}.
 * Mirrors the readiness signal exposed by {@code /actuator/health/readiness}.
 */
@RestController
public class RootHealthController {

    private final OcrModelsHealthIndicator modelsHealth;
    private final ApplicationAvailability availability;

    public RootHealthController(OcrModelsHealthIndicator modelsHealth, ApplicationAvailability availability) {
        this.modelsHealth = modelsHealth;
        this.availability = availability;
    }

    @GetMapping("/")
    public ResponseEntity<Map<String, Object>> health() {
        Health models = modelsHealth.health();
        ReadinessState readinessState = availability.getReadinessState();
        boolean ready = models.getStatus() == Status.UP
                && readinessState == ReadinessState.ACCEPTING_TRAFFIC;

        Map<String, Object> components = new LinkedHashMap<>();
        components.put("readinessState", readinessState.name());
        components.put("ocrModels", models.getStatus().getCode());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", ready ? Status.UP.getCode() : Status.DOWN.getCode());
        body.put("service", "ocr-project");
        body.put("components", components);

        return ResponseEntity.status(ready ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }
}
