# OCR Project Guidance

## Stack

- Spring Boot 4.1.3, Spring Framework 7, Java 21
- Maven wrapper: `./mvnw`
- Jakarta EE 11, Jackson 3, JSpecify `@NullMarked` packages
- ONNX Runtime (`1.32.0`), OpenCV (`4.9.0-0`), JTS (`1.20.0`)

## Commands

- Build and verify: `./mvnw verify`
- Run tests: `./mvnw test`
- Single test class: `./mvnw -Dtest=OcrControllerTest test`
- Run locally (requires ONNX model files): `./mvnw spring-boot:run`

## Conventions

- Controllers are HTTP adapters only (`OcrController`); business/inference orchestration lives in `OcrService`.
- Error responses use RFC 9457 `ProblemDetail` (`ProblemDetailExceptionHandler` extending `ResponseEntityExceptionHandler`).
- Success responses use `ApiResponse<T>`.
- Native API versioning uses Spring Framework 7 path-segment resolution (`/api/{version}/ocr/...`).
- Configuration uses validated `@ConfigurationProperties("ocr")` (`OcrProperties`).
- Always release OpenCV `Mat` instances inside `try/finally` blocks.
