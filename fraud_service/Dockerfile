FROM eclipse-temurin:21-jdk AS builder
WORKDIR /app
COPY gradlew settings.gradle ./
COPY gradle/ gradle/
COPY common-lib/ common-lib/
COPY fraud_service/ fraud_service/
RUN --mount=type=cache,id=microbank-gradle,target=/root/.gradle,sharing=locked chmod +x ./gradlew && ./gradlew :fraud_service:bootJar --no-daemon

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=builder /app/fraud_service/build/libs/*.jar app.jar
EXPOSE 8088
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
