# Backend image for LOCAL TESTING (docker compose --profile app up --build).
# Build context: the repository root (needs the Maven wrapper and the root pom).
# Tests and quality gates run in CI and with ./mvnw verify; this image only packages the app.

FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY mvnw pom.xml ./
COPY .mvn .mvn
COPY backend/pom.xml backend/pom.xml
RUN ./mvnw -B -q -pl backend dependency:go-offline
COPY backend/src backend/src
RUN ./mvnw -B -q -pl backend package -DskipTests \
    && cp backend/target/kommunfix-backend-*.jar /app.jar

FROM eclipse-temurin:25-jre
RUN useradd --system --uid 10001 kommunfix
USER kommunfix
COPY --from=build /app.jar /app/app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
