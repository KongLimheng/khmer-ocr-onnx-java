package com.ocr.project;

import com.ocr.project.dto.ApiResponse;
import com.ocr.project.dto.OcrDetectResponse;
import com.ocr.project.dto.OcrModelInfoResponse;
import com.ocr.project.dto.OcrResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class OcrIntegrationTest {

    @Autowired
    private RestTestClient restTestClient;

    private static final ParameterizedTypeReference<ApiResponse<OcrResponse>> OCR_TYPE =
            new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<ApiResponse<OcrDetectResponse>> DETECT_TYPE =
            new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<ApiResponse<OcrModelInfoResponse>> MODEL_TYPE =
            new ParameterizedTypeReference<>() {};

    @Test
    void extract_withRenderedTextImage_shouldDetectAndRecognizeViaOnnx() throws Exception {
        byte[] png = renderTextImage("HELLO KHMER OCR 2026", "SPRING BOOT 4 API");

        MultiValueMap<String, Object> body = multipartBody("sample.png", MediaType.IMAGE_PNG, png);

        ApiResponse<OcrResponse> response = restTestClient.post()
                .uri("/api/v1.0/ocr/extract")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(body)
                .exchange()
                .expectStatus().isOk()
                .expectBody(OCR_TYPE)
                .returnResult()
                .getResponseBody();

        assertThat(response).isNotNull();
        assertThat(response.success()).isTrue();
        assertThat(response.data()).isNotNull();
        assertThat(response.data().width()).isEqualTo(900);
        assertThat(response.data().height()).isEqualTo(320);
        assertThat(response.data().text()).contains("HELLO", "2026", "SPRING", "BOOT");
        assertThat(response.data().lines()).isNotEmpty();
        assertThat(response.data().blocks()).isNotEmpty();
    }

    @Test
    void detect_withRenderedTextImage_shouldReturnBoundingBoxes() throws Exception {
        byte[] png = renderTextImage("TEXT DETECTION CHECK", null);

        MultiValueMap<String, Object> body = multipartBody("detect.png", MediaType.IMAGE_PNG, png);

        ApiResponse<OcrDetectResponse> response = restTestClient.post()
                .uri("/api/v1.0/ocr/detect")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(body)
                .exchange()
                .expectStatus().isOk()
                .expectBody(DETECT_TYPE)
                .returnResult()
                .getResponseBody();

        assertThat(response).isNotNull();
        assertThat(response.success()).isTrue();
        assertThat(response.data().boxes()).isNotEmpty();
        assertThat(response.data().scores()).hasSameSizeAs(response.data().boxes());
    }

    @Test
    void models_andReadinessProbe_shouldReportOnnxModelsLoaded() {
        ApiResponse<OcrModelInfoResponse> models = restTestClient.get()
                .uri("/api/v1.0/ocr/models")
                .exchange()
                .expectStatus().isOk()
                .expectBody(MODEL_TYPE)
                .returnResult()
                .getResponseBody();

        assertThat(models).isNotNull();
        assertThat(models.success()).isTrue();
        assertThat(models.data().charsetSize()).isEqualTo(213);
        assertThat(models.data().detector().loaded()).isTrue();
        assertThat(models.data().detector().metadata().get("anaksor_spec")).isEqualTo("det-repvit-dbpp-v1");
        assertThat(models.data().recognizer().loaded()).isTrue();
        assertThat(models.data().recognizer().metadata().get("anaksor_spec")).isEqualTo("rec-svtrv2-v4");

        restTestClient.get()
                .uri("/actuator/health/readiness")
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void extract_withNonImagePayload_shouldReturn415ProblemDetail() {
        MultiValueMap<String, Object> body = multipartBody(
                "fake.png", MediaType.IMAGE_PNG, "not-a-valid-image".getBytes());

        restTestClient.post()
                .uri("/api/v1.0/ocr/extract")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(body)
                .exchange()
                .expectStatus().isEqualTo(415);
    }

    private static MultiValueMap<String, Object> multipartBody(
            String filename, MediaType contentType, byte[] bytes) {
        HttpHeaders partHeaders = new HttpHeaders();
        partHeaders.setContentType(contentType);
        ByteArrayResource resource = new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return filename;
            }
        };
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("image", new HttpEntity<>(resource, partHeaders));
        return body;
    }

    private static byte[] renderTextImage(String line1, String line2) throws IOException {
        BufferedImage img = new BufferedImage(900, 320, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, 900, 320);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(Color.BLACK);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 48));
            g.drawString(line1, 60, 110);
            if (line2 != null) {
                g.drawString(line2, 60, 220);
            }
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return baos.toByteArray();
    }
}
