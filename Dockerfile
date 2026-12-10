# syntax=docker/dockerfile:1

# ---------------------------------------------------------------------------
# Build stage: resolve dependencies first so source edits reuse the Maven cache.
# ---------------------------------------------------------------------------
FROM --platform=$BUILDPLATFORM eclipse-temurin:21-jdk-jammy AS build

WORKDIR /workspace

COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    ./mvnw -B -ntp -Dmaven.test.skip=true dependency:go-offline

COPY src/ src/
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    ./mvnw -B -ntp -Dmaven.test.skip=true package

# Split the executable jar into Spring Boot layers for better runtime caching.
RUN java -Djarmode=tools -jar target/ocr-project-*.jar extract \
        --layers --destination /workspace/extracted

# ---------------------------------------------------------------------------
# Runtime stage: JRE only, non-root user, no build tools.
# ---------------------------------------------------------------------------
FROM eclipse-temurin:21-jre-jammy AS runtime

ARG APP_UID=10001
ARG APP_GID=10001

RUN groupadd --gid ${APP_GID} app \
    && useradd --uid ${APP_UID} --gid app \
        --home-dir /app --no-create-home --shell /usr/sbin/nologin app \
    && mkdir -p /app/models \
    && chown app:app /app /app/models

WORKDIR /app

ENV OCR_DET_MODEL_PATH=/app/models/det.onnx \
    OCR_REC_MODEL_PATH=/app/models/rec.onnx \
    ORT_DISABLE_TELEMETRY=1 \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=65 -XX:+ExitOnOutOfMemoryError -XX:+UseG1GC -Djava.awt.headless=true"

COPY --from=build --chown=app:app /workspace/extracted/dependencies/ ./
COPY --from=build --chown=app:app /workspace/extracted/spring-boot-loader/ ./
COPY --from=build --chown=app:app /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build --chown=app:app /workspace/extracted/application/ ./
COPY --chown=app:app det.onnx rec.onnx /app/models/

# The tools-mode layer extraction emits a thin jar whose manifest references lib/.
# Give it a stable name so image and application versions can move independently.
RUN mv /app/ocr-project-*.jar /app/application.jar

USER app:app

EXPOSE 8080 8081

HEALTHCHECK --interval=15s --timeout=5s --start-period=90s --retries=5 \
    CMD curl -fsS http://127.0.0.1:8080/actuator/health/readiness || exit 1

ENTRYPOINT ["java", "-jar", "/app/application.jar"]
