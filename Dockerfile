# ── Stage 1: Build ──────────────────────────────────────────────────────────────
FROM eclipse-temurin:21-jdk-alpine AS builder

RUN apk add --no-cache maven

WORKDIR /build

COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN chmod +x mvnw

COPY src ./src
RUN mvn clean package -DskipTests -q


# ── Stage 2: Runtime ─────────────────────────────────────────────────────────────
FROM eclipse-temurin:21-jre-alpine AS runtime

# 🔥 Install curl (VERY IMPORTANT) + create user
RUN apk add --no-cache curl && \
    addgroup -S gateway && \
    adduser -S gateway -G gateway

WORKDIR /app

COPY --from=builder /build/target/api-gateway-1.0.0.jar app.jar

# ✅ Clean JVM options (removed --enable-preview)
ENV JAVA_OPTS="\
  -XX:MaxRAMPercentage=75 \
  -XX:+UseContainerSupport \
  -XX:+UseG1GC \
  -XX:G1HeapRegionSize=4m \
  -Djava.security.egd=file:/dev/./urandom"

USER gateway

EXPOSE 8080

# ✅ Proper healthcheck (checks actual UP status)
HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=5 \
  CMD curl -f http://localhost:8080/actuator/health || exit 1

  ENTRYPOINT ["java","-jar","app.jar"]