# syntax=docker/dockerfile:1

# ---- Stage 1: Build & test ----
FROM eclipse-temurin:17-jdk-alpine AS build
WORKDIR /workspace

COPY pom.xml .
COPY src ./src

# Use Maven wrapper or install maven inside build image
RUN apk add --no-cache maven \
    && mvn -B clean package -DskipTests

# ---- Stage 2: Minimal non-root runtime ----
FROM eclipse-temurin:17-jre-alpine AS runtime
WORKDIR /app

# Create dedicated non-root user & group
RUN addgroup -S appgroup && adduser -S appuser -G appgroup -u 10001

COPY --from=build /workspace/target/mysql-crd-java-1.0.0.jar /app/app.jar
RUN chown appuser:appgroup /app/app.jar

USER 10001:10001

EXPOSE 8080

ENV JAVA_TOOL_OPTIONS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"
ENV MYSQL_CRD_EXPORT_ENABLED=false
ENV MYSQL_CRD_CONTROLLER_ENABLED=true
ENV MYSQL_CRD_NAMESPACE=default

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
