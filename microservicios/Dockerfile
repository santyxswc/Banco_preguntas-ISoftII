# syntax=docker/dockerfile:1
# Imagen de los microservicios del Banco de Preguntas (RNF #3).
# Un solo Dockerfile sirve para los siete servicios: la etapa de compilación es común y la
# etapa final copia el jar del servicio indicado en SERVICE.
#
#   docker build --build-arg SERVICE=question-service -t bp-question-service .
#
# Con Docker Compose no hace falta invocarlo a mano: `docker compose up -d --build`.

# ---------- Etapa 1: compilación (Maven + JDK 21) ----------
FROM maven:3.10.0-eclipse-temurin-27 AS build
WORKDIR /workspace

# Primero los pom.xml: mientras no cambien, la descarga de dependencias queda en la caché de capas
COPY pom.xml .
COPY shared-contracts/pom.xml shared-contracts/
COPY user-service/pom.xml user-service/
COPY question-service/pom.xml question-service/
COPY validation-service/pom.xml validation-service/
COPY lifecycle-service/pom.xml lifecycle-service/
COPY review-service/pom.xml review-service/
COPY notification-service/pom.xml notification-service/
COPY api-gateway/pom.xml api-gateway/
# Maven Central limita las descargas de los equipos compartidos (HTTP 429): se reintenta con espera.
# Si los cuatro intentos fallan, la construcción falla: el error no se oculta.
RUN --mount=type=cache,target=/root/.m2 \
    for intento in 1 2 3 4; do \
        mvn -B -q -DskipTests dependency:go-offline && exit 0; \
        echo "Descarga de dependencias: intento $intento fallido"; sleep $((intento * 45)); \
    done; exit 1

# Código fuente de todos los módulos y empaquetado (las pruebas corren en el CI, no en la imagen)
COPY shared-contracts/src shared-contracts/src
COPY user-service/src user-service/src
COPY question-service/src question-service/src
COPY validation-service/src validation-service/src
COPY lifecycle-service/src lifecycle-service/src
COPY review-service/src review-service/src
COPY notification-service/src notification-service/src
COPY api-gateway/src api-gateway/src
RUN --mount=type=cache,target=/root/.m2 \
    ( for intento in 1 2 3; do \
          mvn -B -q -DskipTests package && exit 0; \
          echo "Empaquetado: intento $intento fallido"; sleep $((intento * 45)); \
      done; exit 1 ) \
    && mkdir /jars \
    && for s in user-service question-service validation-service lifecycle-service review-service notification-service api-gateway; do \
         cp "$s/target/$s-1.0.0-SNAPSHOT.jar" "/jars/$s.jar"; \
       done

# ---------- Etapa 2: ejecución (solo JRE, usuario sin privilegios) ----------
FROM eclipse-temurin:25-jre-alpine AS runtime
ARG SERVICE
# Parches de seguridad del sistema base publicados después de la imagen, y usuario sin privilegios
RUN apk upgrade --no-cache && addgroup -S app && adduser -S app -G app
WORKDIR /app
COPY --from=build /jars/${SERVICE}.jar app.jar
USER app
# Límite de memoria relativo al del contenedor
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+UseSerialGC"
# Salud genérica para los siete servicios (cada uno escucha en un puerto distinto): el contenedor
# está sano cuando la JVM ya tiene un puerto TCP a la escucha (se exige que el puerto sea de java:
# el DNS interno de Docker también escucha dentro del contenedor). Docker Compose la reemplaza por
# una sonda específica de cada servicio; esta cubre a quien ejecute la imagen con `docker run`.
HEALTHCHECK --interval=10s --timeout=5s --start-period=40s --retries=18 \
    CMD netstat -ltnp 2>/dev/null | grep -q 'LISTEN.*java' || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
