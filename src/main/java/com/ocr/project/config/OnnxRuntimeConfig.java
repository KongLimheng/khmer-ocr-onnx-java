package com.ocr.project.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.ocr.project.engine.OpenCvLoader;

import ai.onnxruntime.OrtEnvironment;

/**
 * Infrastructure configuration for native OpenCV initialization and the shared
 * ONNX Runtime environment.
 */
@Configuration(proxyBeanMethods = false)
public class OnnxRuntimeConfig {

    @Bean
    OrtEnvironment ortEnvironment() {
        OpenCvLoader.ensureLoaded();
        return OrtEnvironment.getEnvironment();
    }
}
