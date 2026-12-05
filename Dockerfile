# Servidor de Sendero Seguro con la consola web incluida, listo para correr con Docker.
#
#   docker compose up --build        (levanta base de datos, servidor y datos de demostración)
#
# Etapas:
#   construccion  compila la consola web (Node) y el jar del servidor (Gradle, Java 21)
#   servidor      imagen final: solo Java 21 y el jar
#   demo          herramienta que siembra las cuentas y el historial de demostración

# ---------------------------------------------------------------- construcción
FROM eclipse-temurin:21-jdk AS construccion
COPY --from=node:22-bookworm-slim /usr/local/bin/node /usr/local/bin/node
COPY --from=node:22-bookworm-slim /usr/local/lib/node_modules /usr/local/lib/node_modules
RUN ln -s /usr/local/lib/node_modules/npm/bin/npm-cli.js /usr/local/bin/npm

WORKDIR /src
COPY gradlew gradle.properties settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
# La imagen solo arma el servidor: se quita la app Android del proyecto para no necesitar el SDK de Android.
RUN sed -i '/include(":app")/d' settings.gradle.kts

COPY web/package.json web/package-lock.json web/
RUN cd web && npm ci --no-audit --no-fund

COPY web web
COPY server server
RUN ./gradlew --no-daemon -q :server:buildFatJar

# ---------------------------------------------------------------- servidor
FROM eclipse-temurin:21-jre AS servidor
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=construccion /src/server/build/libs/sendero-seguro-server.jar /app/servidor.jar
RUN mkdir -p /app/archivos
ENV ALMACEN_CARPETA=/app/archivos
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=40s --retries=12 \
  CMD curl -fs http://localhost:8080/api/v1/salud || exit 1
ENTRYPOINT ["java", "-jar", "/app/servidor.jar"]

# ---------------------------------------------------------------- demo
FROM eclipse-temurin:21-jdk AS demo
RUN apt-get update \
 && apt-get install -y --no-install-recommends python3 apache2-utils postgresql-client curl \
 && rm -rf /var/lib/apt/lists/*
WORKDIR /herramientas
COPY server/herramientas/sembrar_demo.py server/herramientas/CifrarAutor.java server/herramientas/iniciar_demo.sh ./
CMD ["sh", "iniciar_demo.sh"]
