# syntax=docker/dockerfile:1
# Runtime image: jre = small default, jdk = profiling mode (jcmd, jstack), see docker-compose.profiling.yml
ARG JAVA_RUNTIME=jre

# ---------- build stage ----------
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /src
# 1) wrapper + pom first → dependency layer stays cached until pom.xml changes (P177)
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw
RUN --mount=type=cache,target=/root/.m2 ./mvnw -q -B dependency:go-offline
# 2) sources
COPY src src
RUN --mount=type=cache,target=/root/.m2 ./mvnw -q -B package -DskipTests \
 && java -Djarmode=tools -jar target/app.jar extract --layers --launcher --destination /extracted

# ---------- runtime stage ----------
FROM eclipse-temurin:21-${JAVA_RUNTIME}-alpine
RUN apk add --no-cache tzdata \
 && addgroup -S app && adduser -S app -G app \
 && mkdir -p /dumps && chown app:app /dumps
WORKDIR /app
# layers ordered from least to most frequently changed
COPY --from=build /extracted/dependencies/ ./
COPY --from=build /extracted/spring-boot-loader/ ./
COPY --from=build /extracted/snapshot-dependencies/ ./
COPY --from=build /extracted/application/ ./
USER app
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
