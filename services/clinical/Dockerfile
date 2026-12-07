# Contexto de build: raiz do repositório (precisa de proto/ para gerar o código gRPC).
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY services/clinical/pom.xml .
COPY proto/ /proto/
RUN mvn -B -q -Dproto.dir=/proto dependency:go-offline
COPY services/clinical/src ./src
RUN mvn -B -q -Dproto.dir=/proto package -DskipTests

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S app && adduser -S app -G app
USER app
COPY --from=build /src/target/clinical.jar app.jar
EXPOSE 8080 9090
ENTRYPOINT ["java", "-jar", "app.jar"]
