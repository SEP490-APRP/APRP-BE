# ============================================================
# Stage 1: Build fat JAR (Java 21 + Maven 3.9.12)
# ============================================================
FROM maven:3.9.12-eclipse-temurin-21-alpine AS builder
WORKDIR /build

# Tải sẵn dependencies để tận dụng Docker layer cache khi chỉ sửa code
COPY pom.xml ./
RUN mvn dependency:go-offline -B

# Copy mã nguồn và build JAR (bỏ qua test trong image build)
COPY src ./src
RUN mvn clean package -DskipTests -B

# ============================================================
# Stage 2: Runtime JRE 21 (Ubuntu Jammy / glibc — tương thích gRPC netty-tcnative của Google Cloud Vision)
# ============================================================
FROM eclipse-temurin:21-jre-jammy AS runtime
WORKDIR /app

# Cài tzdata (cho Asia/Ho_Chi_Minh) và curl (cho Docker healthcheck)
RUN apt-get update && apt-get install -y --no-install-recommends tzdata curl \
    && ln -snf /usr/share/zoneinfo/Asia/Ho_Chi_Minh /etc/localtime \
    && echo "Asia/Ho_Chi_Minh" > /etc/timezone \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system appgroup \
    && useradd --system --gid appgroup appuser

COPY --from=builder /build/target/*.jar /app/app.jar

RUN chown -R appuser:appgroup /app
USER appuser

ENV TZ=Asia/Ho_Chi_Minh \
    SPRING_PROFILES_ACTIVE=server \
    JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -XX:+UseG1GC"

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD curl -fsS http://localhost:8080/api/categories > /dev/null || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -Duser.timezone=Asia/Ho_Chi_Minh -jar /app/app.jar"]
