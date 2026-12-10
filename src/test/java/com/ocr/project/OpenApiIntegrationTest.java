package com.ocr.project;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class OpenApiIntegrationTest {

    @Autowired
    private RestTestClient restTestClient;

    @Test
    void apiDocs_shouldDescribeVersionedOcrEndpoints() {
        restTestClient.get()
                .uri("/v3/api-docs")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.info.title").isEqualTo("Khmer OCR API")
                .jsonPath("$.tags[0].name").isEqualTo("OCR")
                .jsonPath("$.paths['/api/1.0/ocr/extract'].post.operationId").isEqualTo("extractText")
                .jsonPath("$.paths['/api/1.0/ocr/extract'].post.responses['200']"
                        + ".content['application/json'].schema['$ref']")
                .isEqualTo("#/components/schemas/ApiResponseOcrResponse")
                .jsonPath("$.paths['/api/1.0/ocr/extract'].post.responses['400']"
                        + ".content['application/problem+json'].schema['$ref']")
                .isEqualTo("#/components/schemas/ProblemDetail")
                .jsonPath("$.paths['/api/1.0/ocr/extract'].post.parameters[?(@.name == 'thresh')]").isNotEmpty()
                .jsonPath("$.paths['/api/1.0/ocr/detect'].post.responses['200']"
                        + ".content['application/json'].schema['$ref']")
                .isEqualTo("#/components/schemas/ApiResponseOcrDetectResponse")
                .jsonPath("$.paths['/api/1.0/ocr/models'].get.responses['200']").exists();
    }

    @Test
    void root_shouldReturnReadinessHealth() {
        restTestClient.get()
                .uri("/")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.status").isEqualTo("UP")
                .jsonPath("$.components.ocrModels").isEqualTo("UP")
                .jsonPath("$.components.readinessState").isEqualTo("ACCEPTING_TRAFFIC");
    }

    @Test
    void swaggerUi_shouldBeServed() {
        restTestClient.get()
                .uri("/swagger-ui/index.html")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML);
    }
}
