# ocr-project

Spring Boot 4.1.3 (Java 21) REST API for Khmer and Latin OCR from images using ONNX Runtime (`1.32.0`), OpenCV (`4.9.0-0`), JTS (`1.20.0`), and springdoc-openapi (`3.2.1`).

## Models

Uses the two existing ONNX models in the repository root:

- **Detector (`det-repvit-dbpp-v1`)**: `det.onnx` (RepViT + RSEFPN + ASF + DBNet++ head)
- **Recognizer (`rec-svtrv2-v4`)**: `rec.onnx` (SVTRv2-B encoder + CTC head, 213-class vocabulary from `src/main/resources/ocr/khmer_dict_v3.txt`)

Override paths at runtime with `OCR_DET_MODEL_PATH` and `OCR_REC_MODEL_PATH`.

## Endpoints

Base path uses Spring Framework 7 native path-segment API versioning (`/api/{version}/ocr`, default `1.0`).

- `POST /api/v1.0/ocr/extract` (`multipart/form-data`, field `image`): runs text detection, line cropping/long-line stitching, SVTRv2 CTC recognition, Khmer canonical normalization, and reading-order layout analysis.
  - Optional query/form parameters: `thresh`, `boxThresh`, `unclipRatio`, `minRecScore`, `limitSideLen`, `minSideLen`, `tryVertical`, `try180`, `includeBlocks`, `includeLines`.
- `POST /api/v1.0/ocr/detect` (`multipart/form-data`, field `image`): returns detected line polygons and confidence scores.
- `GET /api/v1.0/ocr/models`: returns loaded ONNX model metadata, input/output shapes, and charset size.
- `GET /`: readiness health check for load balancers (`200` with `{"status":"UP"}`, or `503` while shutting down or if a model is unavailable).
- `GET /actuator/health/readiness`: actuator readiness probe including the `ocrModels` health check.

Errors follow RFC 9457 (`application/problem+json`) via `ProblemDetailExceptionHandler`.

## API Documentation

- **Swagger UI**: http://localhost:8080/swagger-ui.html
- **OpenAPI document**: http://localhost:8080/v3/api-docs (JSON) or `/v3/api-docs.yaml`

springdoc-openapi generates the document at runtime. It includes the versioned `/api/1.0` paths, multipart upload fields, all OCR option parameters, success schemas, and RFC 9457 error responses.

Disable the docs in production:

```yaml
springdoc:
  api-docs:
    enabled: false
  swagger-ui:
    enabled: false
```

## Build & Run

```bash
./mvnw verify
./mvnw spring-boot:run
```

Example request:

```bash
curl -F "image=@sample.png" http://localhost:8080/api/v1.0/ocr/extract
```

## Docker Deployment

The repository ships a production-oriented multi-stage image and a Compose stack. Requirements: Docker Engine 24+ with Compose v2.

### Quick start

```bash
cp .env.example .env        # optional; the defaults work without a .env
docker compose up -d --build
docker compose ps
```

Verify the deployment:

```bash
# Root readiness check (includes the ONNX model check) and actuator readiness.
curl -fsS http://localhost:8080/
curl -fsS http://localhost:8081/actuator/health/readiness

# API and interactive docs
curl -fsS http://localhost:8080/v3/api-docs >/dev/null
curl -F "image=@sample.png" http://localhost:8080/api/v1.0/ocr/extract
```

- Swagger UI: http://localhost:8080/swagger-ui.html
- API: http://localhost:8080/api/1.0/ocr/...
- Root health: http://localhost:8080/
- Actuator: http://localhost:8081/actuator/health/readiness (loopback only)

The API is bound to `127.0.0.1` by default. Set `OCR_BIND_ADDRESS=0.0.0.0` only when a firewall or reverse proxy protects the host.

### What the deployment provides

- Multi-stage build (Maven + JDK) producing a JRE-only runtime image; Maven dependencies and Spring Boot layers are cached between builds.
- Non-root user (UID/GID `10001`), read-only root filesystem, all Linux capabilities dropped, `no-new-privileges`, PID limit, and a `tmpfs` `/tmp` for multipart uploads and JNI native-library extraction.
- Readiness health check that fails until both ONNX models are loaded; Compose waits for it before starting the TLS proxy.
- Actuator on the separate management port `8081` (bound to loopback), so metrics and health details are not exposed through the public API port or proxy. Override `OCR_MANAGEMENT_BIND_ADDRESS` only if you need remote access to actuator.
- Memory limit, graceful shutdown (`stop_grace_period: 40s`), and bounded `json-file` logs.
- Models (`det.onnx`, `rec.onnx`) baked into the image for immutable deployments.

### HTTPS with Caddy

The optional `tls` profile runs Caddy as an automatic-HTTPS reverse proxy with HTTP/2 and HTTP/3, compression, a 30 MB request-body limit, and security headers.

```bash
# Point OCR_DOMAIN's DNS record at this host and allow inbound 80/443 first.
OCR_DOMAIN=ocr.example.com docker compose --profile tls up -d
```

Caddy obtains and renews Let's Encrypt certificates automatically. Use `OCR_DOMAIN=localhost` for local testing; Caddy then uses its internal CA, so browsers show a certificate warning. With the proxy enabled, keep `OCR_BIND_ADDRESS=127.0.0.1` so clients cannot bypass TLS by calling port 8080 directly.

### Operations

```bash
docker compose logs -f --tail=200 ocr-api          # application logs
docker compose restart ocr-api                     # restart the API
docker compose down                                # stop the stack (volumes kept)
docker compose build --pull && docker compose up -d # rebuild after code or model changes
```

To change models without rebuilding the image, place the new files next to `docker-compose.yaml`, uncomment the two read-only model bind mounts, and run `docker compose up -d`.

To publish the image to a registry and deploy it elsewhere:

```bash
docker build -t ghcr.io/ORG/ocr-project:1.0.0 .
docker push ghcr.io/ORG/ocr-project:1.0.0
```

Then, on the target host, set `OCR_IMAGE=ghcr.io/ORG/ocr-project:1.0.0` and run `docker compose pull && docker compose up -d`. Pin an immutable version tag or digest for production; avoid deploying `latest`.

### Sizing and tuning

The OCR models total roughly 95 MB on disk and ONNX Runtime allocates native memory outside the Java heap, so the default 2 GB container limit and 65% heap ratio leave headroom for native buffers. Give production instances at least 2 vCPUs; inference throughput scales with available cores. Useful overrides in `.env`:

| Variable | Default | Purpose |
| --- | --- | --- |
| `OCR_MEMORY_LIMIT` | `2g` | Container memory limit |
| `JAVA_TOOL_OPTIONS` | `-XX:MaxRAMPercentage=65 -XX:+ExitOnOutOfMemoryError -XX:+UseG1GC -Djava.awt.headless=true` | JVM flags |
| `OCR_INTRA_OP_THREADS` | `0` (auto) | ONNX intra-op threads |
| `OCR_INTER_OP_THREADS` | `0` (auto) | ONNX inter-op threads |
| `SPRINGDOC_ENABLED` | `true` | Set `false` to disable Swagger UI and `/v3/api-docs` |
| `OCR_DOMAIN` | `localhost` | Domain for the optional Caddy TLS profile |
