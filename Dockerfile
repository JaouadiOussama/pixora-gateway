# Build stage: tests and formatting already ran in CI (java-ci.yml), so the image build only packages.
FROM eclipse-temurin:25-jdk@sha256:ce2ef9d2d67a68de5e196d4de9d743327c44a10b57fe02ec39f572c652cacfd3 AS build
# unzip makes the wrapper download the .zip, the file whose checksum maven-wrapper.properties pins (without it
# the wrapper falls back to the .tar.gz and the checksum fails). This stage is not shipped.
RUN apt-get update \
    && apt-get install --yes --no-install-recommends unzip \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /workspace
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN ./mvnw --batch-mode --no-transfer-progress dependency:go-offline
COPY src src
RUN ./mvnw --batch-mode --no-transfer-progress package -DskipTests \
    && mv target/pixora-gateway-*.jar target/application.jar

# Run stage: no configuration baked in, everything comes from environment variables (deployment.md).
FROM eclipse-temurin:25-jre@sha256:4ed132f6832e9804b123e89a849a7b4502756ae64a4ee08ebab939d9d5d0a9fa
RUN useradd --system --uid 10001 --no-create-home pixora
USER 10001
WORKDIR /app
COPY --from=build /workspace/target/application.jar application.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "application.jar"]
