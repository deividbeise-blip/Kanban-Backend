# syntax=docker/dockerfile:1

# ---------- Etapa 1: build com Maven + JDK 21 ----------
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace

# Wrapper e pom primeiro: a camada de dependências só é refeita quando o pom muda.
COPY mvnw pom.xml ./
COPY .mvn .mvn
# Garante LF e bit de execução mesmo se o contexto vier de um checkout Windows.
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw \
    && ./mvnw -B -q dependency:go-offline

COPY src src
RUN ./mvnw -B -q -DskipTests package \
    && cp target/*.jar app.jar

# ---------- Etapa 2: execução com JRE 21 enxuto ----------
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

RUN addgroup -S app && adduser -S app -G app
COPY --from=build --chown=app:app /workspace/app.jar app.jar
USER app

# Limita o heap a 75% da memória do container (plano gratuito tem ~512 MB).
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
# O Render/Railway injeta PORT; 8080 é só o padrão local.
EXPOSE 8080

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
