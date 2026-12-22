# Build stage: tests and formatting already ran in CI (java-ci.yml), so the image build only packages.
FROM eclipse-temurin:25-jdk@sha256:a3004be8af9de358fb952d3535a3c3475d16d32430b9dff29f91a6fb8f9c8677 AS build
# unzip makes the wrapper download the .zip, the file whose checksum maven-wrapper.properties pins (without it
# the wrapper falls back to the .tar.gz and the checksum fails). This stage is not shipped.
RUN apt-get update \
    && apt-get install --yes --no-install-recommends unzip \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /workspace
COPY .mvn .mvn
COPY mvnw pom.xml ./
# go-offline alone skips the compiler's annotationProcessorPaths (Error Prone, NullAway), so this layer also
# runs `package` on a stub class. It downloads everything the real build needs and is cached until pom.xml
# changes; the real build below runs offline (-o), so a source change never reaches Maven Central.
RUN mkdir -p src/main/java \
    && echo 'class Warmup {}' > src/main/java/Warmup.java \
    && ./mvnw --batch-mode --no-transfer-progress dependency:go-offline package -DskipTests -Dspring-boot.repackage.skip=true \
    && rm -rf src target
COPY src src
RUN ./mvnw --batch-mode --no-transfer-progress --offline package -DskipTests \
    && mv target/pixora-user-service-*.jar target/application.jar

# Run stage: no configuration baked in, everything comes from environment variables (deployment.md).
FROM eclipse-temurin:25-jre@sha256:daac5882d913911e9e6a8636545b89fa774963a97a2f18f57825d288246ff15a
# image.yml passes today's date, so the first build of each day reruns the package upgrades below instead of
# reusing them from the build cache (ci.md, "Package upgrades and the build cache").
ARG PKG_REFRESH
# CVE-2026-136270 (glibc): the base digest ships 2.43-2ubuntu2.7, Ubuntu fixed it in 2.43-2ubuntu2.8.
# Remove this line once the base digest above has glibc 2.43-2ubuntu2.8.
RUN apt-get update \
    && apt-get install --yes --no-install-recommends --only-upgrade libc-bin libc6 libc-gconv-modules-extra locales \
    && rm -rf /var/lib/apt/lists/*
# CVE-2026-150246 (shadow, in login.defs and passwd): the base digest ships 1:4.17.4-2ubuntu3, Ubuntu fixed it in
# 1:4.17.4-2ubuntu3.2. Remove this line once the base digest above has shadow 1:4.17.4-2ubuntu3.2.
RUN apt-get update \
    && apt-get install --yes --no-install-recommends --only-upgrade login.defs passwd \
    && rm -rf /var/lib/apt/lists/*
# CVE-2026-97044, CVE-2026-97047, CVE-2026-97048, CVE-2026-97049 and CVE-2026-97053 (Go stdlib 1.27.3 in
# /usr/bin/pebble, Canonical's service manager): the image never runs it, the entrypoint is java.
# Remove this line once the base digest above ships a pebble built with Go 1.27.5 or later.
RUN rm /usr/bin/pebble
RUN useradd --system --uid 10001 --no-create-home pixora
USER 10001
WORKDIR /app
COPY --from=build /workspace/target/application.jar application.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "application.jar"]
