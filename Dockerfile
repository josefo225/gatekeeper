# Local development image (compose.yaml runs it with the "local" profile). Not a production
# image yet: production deployment is described in the README's Deploy section.

# Build: compile the jar with the project's Gradle wrapper (no JDK needed on the host).
FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace
# Wrapper and build files first, so dependencies stay cached while only the code changes.
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon > /dev/null
COPY src src
# bootJar alone builds only the executable jar (no "-plain" jar), so build/libs has one file.
RUN ./gradlew bootJar --no-daemon -x test

# Run: only the JRE and the jar, as a non-root user.
FROM eclipse-temurin:25-jre
RUN useradd --system --no-create-home gatekeeper
USER gatekeeper
WORKDIR /app
COPY --from=build /workspace/build/libs/*.jar app.jar
EXPOSE 8081 8091
ENTRYPOINT ["java", "-jar", "app.jar"]
