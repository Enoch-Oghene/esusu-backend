# =============================================================================
# Multi-stage build: compile with full JDK + Maven, run on slim JRE.
#
# Not required for the Phase 0 smoke test (which runs the app via
# ./mvnw spring-boot:run against docker-compose infra), but wired now so
# Phase 13's deployment story is already in place.
# =============================================================================

# --- Build stage -------------------------------------------------------------
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /build

# Copy Maven wrapper and pom first for better layer caching
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x ./mvnw && ./mvnw dependency:go-offline -B

# Now copy sources and build
COPY src/ src/
RUN ./mvnw clean package -DskipTests -B

# --- Runtime stage -----------------------------------------------------------
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# Non-root user for the running app
RUN addgroup -S esusu && adduser -S esusu -G esusu
USER esusu

COPY --from=build /build/target/esusu-backend-*.jar app.jar

EXPOSE 8080

# Health check hits the Actuator endpoint
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD wget --quiet --tries=1 --spider http://localhost:8080/actuator/health || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
