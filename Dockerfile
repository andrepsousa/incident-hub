FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /build
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY src src
COPY docker/HealthCheck.java docker/HealthCheck.java
RUN bash mvnw --batch-mode --no-transfer-progress -DskipTests package && javac -d /healthcheck docker/HealthCheck.java

FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
COPY --from=build /build/target/incident-hub-0.0.1-SNAPSHOT.jar /app/app.jar
COPY --from=build /healthcheck /opt/healthcheck
USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=5s --start-period=60s --retries=6 CMD ["java", "-Xmx32m", "-cp", "/opt/healthcheck", "HealthCheck"]
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
