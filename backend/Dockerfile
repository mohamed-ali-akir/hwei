# Image du backend, utilisée par la démo locale (docker-compose.demo.yml).
# Construction en deux étapes : le JDK et Maven ne restent pas dans l'image finale.
FROM eclipse-temurin:25-jdk AS build
WORKDIR /build
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
COPY src/ src/
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q package -DskipTests \
    && cp target/hwei-backend-*.jar /build/hwei.jar

FROM eclipse-temurin:25-jre
# Utilisateur sans droits : le serveur ne tourne jamais en root.
RUN useradd --system --uid 10001 --no-create-home hwei
WORKDIR /app
COPY --from=build /build/hwei.jar /app/hwei.jar
USER hwei
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/hwei.jar"]
