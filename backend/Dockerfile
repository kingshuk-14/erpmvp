# Production image: multi-stage, non-root, read-only-root-filesystem friendly, JVM sized from the container limit.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd -r -u 10001 -s /usr/sbin/nologin alphavyne && mkdir -p /data/objects && chown -R alphavyne /data
COPY --from=build /src/target/alphavyne-backend-*.jar app.jar
USER 10001
EXPOSE 8080 8081
# Liveness on the management port (no curl in the JRE image: plain bash TCP). Orchestrators should use their own probes (see deploy/helm).
HEALTHCHECK --interval=15s --timeout=5s --start-period=120s --retries=5 \
  CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8081 && printf 'GET /actuator/health/liveness HTTP/1.0\\r\\n\\r\\n' >&3 && grep -q '\"UP\"' <&3"]
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
# The default (./data/objects) would be under the root-owned /app; /data/objects is created and owned by the runtime user above.
ENV STORAGE_LOCAL_DIR=/data/objects
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
