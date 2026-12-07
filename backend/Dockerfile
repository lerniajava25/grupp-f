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
# HEIC (iPhone) decoding for the AI copy: libheif + its HEVC decoder plugin (Ubuntu packages).
# Java's System.loadLibrary("heif") looks for libheif.so, which only the -dev package ships: link
# it to the runtime library instead.
RUN apt-get update \
    && apt-get install -y --no-install-recommends libheif1 libheif-plugin-libde265 \
    && rm -rf /var/lib/apt/lists/* \
    && lib="$(find /usr/lib -name 'libheif.so.1' | head -n 1)" \
    && ln -s "$lib" "$(dirname "$lib")/libheif.so" \
    && useradd --system --uid 10001 kommunfix
USER kommunfix
COPY --from=build /app.jar /app/app.jar
EXPOSE 8080
ENTRYPOINT ["java", "--enable-native-access=ALL-UNNAMED", \
    "-Djava.library.path=/usr/lib/x86_64-linux-gnu:/usr/lib/aarch64-linux-gnu:/usr/lib", \
    "-jar", "/app/app.jar"]
