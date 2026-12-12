# Build: docker build -t vendora-api:0.1.0-local .
FROM eclipse-temurin:25-jdk AS build
WORKDIR /build
COPY mvnw pom.xml ./
COPY .mvn .mvn
COPY src/main src/main
# Tests run in scripts/ci-local.sh; they need Docker, which is not available in here.
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -ntp -DskipTests package

FROM eclipse-temurin:25-jre-alpine
RUN adduser -D -H -u 10001 app && mkdir -p /app/logs && chown app /app/logs
WORKDIR /app
COPY --from=build /build/target/vendora-api-*.jar app.jar
USER app
ENV LOG_DIR=/app/logs \
    JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=70
EXPOSE 8080 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
