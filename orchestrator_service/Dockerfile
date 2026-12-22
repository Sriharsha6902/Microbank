FROM eclipse-temurin:21-jdk AS builder
WORKDIR /app
COPY gradlew settings.gradle ./
COPY gradle/ gradle/
COPY common-lib/ common-lib/
COPY orchestrator_service/ orchestrator_service/
RUN --mount=type=cache,id=microbank-gradle,target=/root/.gradle,sharing=locked chmod +x ./gradlew && ./gradlew :orchestrator_service:bootJar --no-daemon

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=builder /app/orchestrator_service/build/libs/*.jar app.jar
EXPOSE 8086
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
