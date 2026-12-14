# Backend image for LOCAL TESTING (docker compose --profile app up --build).
# Build context: the repository root (needs the Maven wrapper and the root pom).
# Tests and quality gates run in CI and with ./mvnw verify; this image only packages the app.

# Java and heif-convert, which turns iPhone photos (HEIC) into JPEG. The libde265 plugin is the HEIC
# decoder; Ubuntu does not install it with libheif. First in the file and without COPY, so that
# HeicDockerImageTest can build only this stage.
FROM eclipse-temurin:25-jre AS runtime
RUN apt-get update \
    && apt-get install -y --no-install-recommends libheif-examples libheif-plugin-libde265 \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --uid 10001 kommunfix
USER kommunfix

FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY mvnw pom.xml ./
COPY .mvn .mvn
COPY backend/pom.xml backend/pom.xml
RUN ./mvnw -B -q -pl backend dependency:go-offline
COPY backend/src backend/src
RUN ./mvnw -B -q -pl backend package -DskipTests \
    && cp backend/target/kommunfix-backend-*.jar /app.jar

FROM runtime
COPY --from=build /app.jar /app/app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
