package com.ocr.project.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;

/**
 * OpenAPI document metadata exposed through springdoc and rendered by Swagger
 * UI.
 */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

    @Bean
    OpenAPI ocrOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Khmer OCR API")
                .version("1.0")
                .description("""
                        REST API for Khmer and Latin OCR from images.

                        * **Extract** runs text detection, line cropping, ONNX recognition, Khmer normalization, \
                        and reading-order layout analysis.
                        * **Detect** returns line polygons and detection confidence scores only.
                        * **Models** reports metadata for the loaded ONNX detector and recognizer.

                        Endpoints are versioned through the path segment (`/api/v1.0/...`). \
                        Errors use RFC 9457 Problem Details (`application/problem+json`), and uploads are limited \
                        to 20 MB and 64 megapixels.
                        """));
    }
}
