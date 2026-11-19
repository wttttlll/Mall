# MallAgent 后端多阶段构建：仅将运行时 JAR 和 JRE 放入最终镜像。
ARG MAVEN_IMAGE=maven:3.9-eclipse-temurin-21
ARG JRE_IMAGE=eclipse-temurin:21-jre-jammy

FROM ${MAVEN_IMAGE} AS build
WORKDIR /workspace

COPY pom.xml .
COPY mall-common ./mall-common
COPY mall-api ./mall-api
COPY mall-user ./mall-user
COPY mall-user-service ./mall-user-service
COPY mall-product ./mall-product
COPY mall-product-service ./mall-product-service
COPY mall-inventory ./mall-inventory
COPY mall-inventory-service ./mall-inventory-service
COPY mall-trade ./mall-trade
COPY mall-trade-service ./mall-trade-service
COPY mall-payment ./mall-payment
COPY mall-aftersale ./mall-aftersale
COPY mall-content ./mall-content
COPY mall-gateway ./mall-gateway
COPY mall-app ./mall-app

RUN mvn -B -DskipTests -pl mall-app -am package

FROM ${JRE_IMAGE}
WORKDIR /app

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system mallagent \
    && useradd --system --gid mallagent --home-dir /app mallagent

COPY --from=build /workspace/mall-app/target/mall-app-*.jar /app/app.jar
RUN chown -R mallagent:mallagent /app

USER mallagent
EXPOSE 8080 8081

ENV JAVA_OPTS="-XX:MaxRAMPercentage=70.0 -XX:InitialRAMPercentage=20.0 -XX:+ExitOnOutOfMemoryError"
STOPSIGNAL SIGTERM

HEALTHCHECK --interval=30s --timeout=5s --start-period=45s --retries=10 \
    CMD curl -fsS http://127.0.0.1:8081/actuator/health/readiness || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
