package com.ocr.project.controller;

import com.ocr.project.service.OcrModelsHealthIndicator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(RootHealthController.class)
class RootHealthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OcrModelsHealthIndicator modelsHealth;

    @MockitoBean
    private ApplicationAvailability availability;

    @Test
    void health_whenModelsLoadedAndAcceptingTraffic_shouldReturnUp() throws Exception {
        when(modelsHealth.health()).thenReturn(Health.up()
                .withDetail("detector", "loaded")
                .withDetail("recognizer", "loaded")
                .build());
        when(availability.getReadinessState()).thenReturn(ReadinessState.ACCEPTING_TRAFFIC);

        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.service").value("ocr-project"))
                .andExpect(jsonPath("$.components.ocrModels").value("UP"))
                .andExpect(jsonPath("$.components.readinessState").value("ACCEPTING_TRAFFIC"));
    }

    @Test
    void health_whenModelsNotLoaded_shouldReturnServiceUnavailable() throws Exception {
        when(modelsHealth.health()).thenReturn(Health.down().build());
        when(availability.getReadinessState()).thenReturn(ReadinessState.ACCEPTING_TRAFFIC);

        mockMvc.perform(get("/"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("DOWN"))
                .andExpect(jsonPath("$.components.ocrModels").value("DOWN"));
    }

    @Test
    void health_whenRefusingTraffic_shouldReturnServiceUnavailable() throws Exception {
        when(modelsHealth.health()).thenReturn(Health.up().build());
        when(availability.getReadinessState()).thenReturn(ReadinessState.REFUSING_TRAFFIC);

        mockMvc.perform(get("/"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("DOWN"))
                .andExpect(jsonPath("$.components.readinessState").value("REFUSING_TRAFFIC"));
    }
}
