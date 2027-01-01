# One image: the React files are built first and put inside the application. See docs/delivery.md#the-image.
# Build it from the folder of this file:  docker build --build-arg COMMIT=$(git rev-parse HEAD) -t vatmatch .
# The base images are pinned by their digest. The packages of the last stage are upgraded while building, so two builds of the same files can differ in small package versions.

# 1. The screens
FROM node:24-alpine@sha256:deb5d6677935319519001805859a80efb24b45a7e9e291f574809f3b938eba6f AS screens
WORKDIR /build
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
RUN npm run build

# 2. The application, with the screens in it. Tests run in CI, not here.
FROM eclipse-temurin:21-jdk-alpine@sha256:c07bb82e004a166b5d3d63b84ad70e2e822f228505e2e0c0b8dfdc2890d22f13 AS application
WORKDIR /build
COPY backend/.mvn .mvn
COPY backend/mvnw backend/pom.xml ./
RUN sh mvnw -B -ntp dependency:go-offline
COPY backend/src src
COPY --from=screens /build/dist src/main/resources/static
# The jar is renamed, so that the image builds whatever version pom.xml names (1.0.0-SNAPSHOT or 1.0.0). /api/info reads the version from inside the jar.
RUN sh mvnw -B -ntp -DskipTests package \
   && test "$(ls target/*.jar | wc -l)" = 1 \
   && mv target/*.jar target/app.jar \
   && java -Djarmode=tools -jar target/app.jar extract --layers --destination /layers

# 3. What runs: a Java runtime, the application, and a normal user
FROM eclipse-temurin:21-jre-alpine@sha256:5d7689f47d670aca766b9503a70bccc2d73b4eb9221ae8f714ae958313c4ce70
# The pinned base can be older than the fixes of its packages, so the packages are brought up to date once more.
# The application files stay owned by root, so the running user can read them but not change them.
RUN apk upgrade --no-cache && addgroup -S -g 10001 vatmatch && adduser -S -u 10001 -G vatmatch -H -h /app -s /sbin/nologin vatmatch
WORKDIR /app
COPY --from=application /layers/dependencies/ ./
COPY --from=application /layers/spring-boot-loader/ ./
COPY --from=application /layers/snapshot-dependencies/ ./
COPY --from=application /layers/application/ ./
USER 10001:10001

# The settings come from the environment (delivery.md, "Where it runs"). Nothing secret is in the image.
# The memory settings fit a limit of 1 GB, and the serial collector and C1 keep the start fast on half a core.
ARG COMMIT=unknown
ENV VATMATCH_COMMIT=${COMMIT} \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=65 -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Xss512k -XX:+ExitOnOutOfMemoryError"
LABEL org.opencontainers.image.title="VatMatch" \
      org.opencontainers.image.revision=${COMMIT} \
      org.opencontainers.image.source="https://github.com/gayashan-indrasankha/VatMatch"

EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=3 \
  CMD wget -q -O /dev/null http://127.0.0.1:8080/actuator/health/readiness || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
