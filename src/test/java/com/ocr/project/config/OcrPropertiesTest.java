package com.ocr.project.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;

import static org.assertj.core.api.Assertions.assertThat;

class OcrPropertiesTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
            .withUserConfiguration(PropertiesConfig.class);

    @EnableConfigurationProperties(OcrProperties.class)
    static class PropertiesConfig {
    }

    @Test
    void bind_withValidProperties_shouldSucceed() {
        contextRunner.withPropertyValues(
                "ocr.models.detector-path=/content/khmer_det_repvit_dbpp_latest.onnx",
                "ocr.models.recognizer-path=/content/khmer_rec_svtrv2_latest.onnx",
                "ocr.models.dict-resource=classpath:ocr/khmer_dict_v3.txt",
                "ocr.models.intra-op-threads=2",
                "ocr.models.inter-op-threads=1",
                "ocr.detector.limit-side-len=1280",
                "ocr.detector.min-side-len=736",
                "ocr.detector.thresh=0.3",
                "ocr.detector.box-thresh=0.5",
                "ocr.detector.unclip-ratio=1.5",
                "ocr.detector.max-candidates=1000",
                "ocr.detector.score-mode=slow",
                "ocr.detector.dilate=false",
                "ocr.recognizer.base-height=48",
                "ocr.recognizer.max-ratio=20",
                "ocr.recognizer.crop-pad-x=0.1",
                "ocr.recognizer.crop-pad-y=0.16",
                "ocr.recognizer.min-rec-score=0.5",
                "ocr.recognizer.batch-size=32",
                "ocr.recognizer.try-vertical=true",
                "ocr.recognizer.try-180=false",
                "ocr.recognizer.normalize-output=true",
                "ocr.limits.max-image-bytes=20971520",
                "ocr.limits.max-image-pixels=64000000",
                "ocr.limits.max-side-pixels=12000"
        ).run(context -> {
            assertThat(context).hasNotFailed();
            OcrProperties props = context.getBean(OcrProperties.class);
            assertThat(props.detector().limitSideLen()).isEqualTo(1280);
            assertThat(props.recognizer().maxRatio()).isEqualTo(20);
        });
    }

    @Test
    void bind_whenMinSideExceedsLimitSide_shouldFailStartup() {
        contextRunner.withPropertyValues(
                "ocr.models.detector-path=/content/khmer_det_repvit_dbpp_latest.onnx",
                "ocr.models.recognizer-path=/content/khmer_rec_svtrv2_latest.onnx",
                "ocr.models.dict-resource=classpath:ocr/khmer_dict_v3.txt",
                "ocr.models.intra-op-threads=0",
                "ocr.models.inter-op-threads=0",
                "ocr.detector.limit-side-len=640",
                "ocr.detector.min-side-len=960",
                "ocr.detector.thresh=0.3",
                "ocr.detector.box-thresh=0.5",
                "ocr.detector.unclip-ratio=1.5",
                "ocr.detector.max-candidates=1000",
                "ocr.detector.score-mode=slow",
                "ocr.detector.dilate=false",
                "ocr.recognizer.base-height=48",
                "ocr.recognizer.max-ratio=20",
                "ocr.recognizer.crop-pad-x=0.1",
                "ocr.recognizer.crop-pad-y=0.16",
                "ocr.recognizer.min-rec-score=0.5",
                "ocr.recognizer.batch-size=32",
                "ocr.recognizer.try-vertical=true",
                "ocr.recognizer.try-180=false",
                "ocr.recognizer.normalize-output=true",
                "ocr.limits.max-image-bytes=20971520",
                "ocr.limits.max-image-pixels=64000000",
                "ocr.limits.max-side-pixels=12000"
        ).run(context -> assertThat(context).hasFailed());
    }
}
