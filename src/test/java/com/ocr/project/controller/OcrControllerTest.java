package com.ocr.project.controller;

import com.ocr.project.dto.OcrDetectResponse;
import com.ocr.project.dto.OcrModelInfoResponse;
import com.ocr.project.dto.OcrResponse;
import com.ocr.project.exception.InvalidImageException;
import com.ocr.project.service.OcrService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(OcrController.class)
class OcrControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OcrService ocrService;

    @Test
    void extract_withValidImage_shouldReturn200AndApiResponse() throws Exception {
        OcrResponse expected = new OcrResponse(
                "សួស្តី",
                List.of(),
                List.of(),
                200,
                80,
                new OcrResponse.OcrTimingResponse(12, 18, 30));
        when(ocrService.extract(any(), any())).thenReturn(expected);

        MockMultipartFile file = new MockMultipartFile(
                "image", "sample.png", MediaType.IMAGE_PNG_VALUE, new byte[]{1, 2, 3, 4});

        mockMvc.perform(multipart("/api/v1.0/ocr/extract").file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.text").value("សួស្តី"))
                .andExpect(jsonPath("$.data.width").value(200))
                .andExpect(jsonPath("$.data.height").value(80));
    }

    @Test
    void extract_withEmptyImage_shouldReturn400ProblemDetail() throws Exception {
        MockMultipartFile empty = new MockMultipartFile(
                "image", "empty.png", MediaType.IMAGE_PNG_VALUE, new byte[0]);

        mockMvc.perform(multipart("/api/v1.0/ocr/extract").file(empty))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("EMPTY_IMAGE"));
    }

    @Test
    void extract_withUnsupportedImageFormat_shouldReturn415ProblemDetail() throws Exception {
        when(ocrService.extract(any(), any()))
                .thenThrow(InvalidImageException.unsupportedMediaType("Unsupported image format"));

        MockMultipartFile file = new MockMultipartFile(
                "image", "bad.txt", MediaType.TEXT_PLAIN_VALUE, "not-an-image".getBytes());

        mockMvc.perform(multipart("/api/v1.0/ocr/extract").file(file))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("UNSUPPORTED_IMAGE_FORMAT"));
    }

    @Test
    void extract_withInvalidOptionRange_shouldReturn400ValidationProblemDetail() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "image", "sample.png", MediaType.IMAGE_PNG_VALUE, new byte[]{1, 2, 3});

        mockMvc.perform(multipart("/api/v1.0/ocr/extract")
                        .file(file)
                        .param("thresh", "1.5"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.violations[0].field").value("thresh"));
    }

    @Test
    void extract_withUnsupportedApiVersion_shouldReturn400ProblemDetail() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "image", "sample.png", MediaType.IMAGE_PNG_VALUE, new byte[]{1, 2, 3});

        mockMvc.perform(multipart("/api/v9.9/ocr/extract").file(file))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void detect_withValidImage_shouldReturn200() throws Exception {
        when(ocrService.detect(any(), any()))
                .thenReturn(new OcrDetectResponse(List.of(), List.of(), 100, 50, 9));

        MockMultipartFile file = new MockMultipartFile(
                "image", "sample.png", MediaType.IMAGE_PNG_VALUE, new byte[]{1, 2, 3});

        mockMvc.perform(multipart("/api/v1.0/ocr/detect").file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.width").value(100));
    }

    @Test
    void models_shouldReturnLoadedModelInfo() throws Exception {
        OcrModelInfoResponse.ModelDetails det = new OcrModelInfoResponse.ModelDetails(
                "/content/khmer_det_repvit_dbpp_latest.onnx",
                true,
                Map.of("anaksor_spec", "det-repvit-dbpp-v1"),
                new OcrModelInfoResponse.ListInfo(Map.of(), Map.of()));
        OcrModelInfoResponse.ModelDetails rec = new OcrModelInfoResponse.ModelDetails(
                "/content/khmer_rec_svtrv2_latest.onnx",
                true,
                Map.of("anaksor_spec", "rec-svtrv2-v4"),
                new OcrModelInfoResponse.ListInfo(Map.of(), Map.of()));
        when(ocrService.modelInfo()).thenReturn(new OcrModelInfoResponse(det, rec, 213));

        mockMvc.perform(get("/api/v1.0/ocr/models"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.charsetSize").value(213))
                .andExpect(jsonPath("$.data.detector.metadata.anaksor_spec").value("det-repvit-dbpp-v1"));
    }
}
