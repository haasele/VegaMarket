# VeganMarket – Server + Web-App in einem Image.  Bauen aus dem Repo-Wurzelverzeichnis:  docker build -f deploy/Dockerfile -t veganmarket .
# HINWEIS: Dieses Image konnte bei der Erstellung nicht gebaut werden (kein Docker-Dienst verfügbar) – bitte einmal testen.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY . .
RUN ./gradlew --no-daemon :server:installDist :composeApp:wasmJsBrowserDistribution

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 --home-dir /app --shell /usr/sbin/nologin app && mkdir -p /data && chown app:app /data
WORKDIR /app
COPY --from=build /src/server/build/install/server/ /app/
COPY --from=build /src/composeApp/build/dist/wasmJs/productionExecutable/ /app/web/
ENV HOST=0.0.0.0 PORT=8081 WEB_DIR=/app/web DB_URL=jdbc:sqlite:/data/veganmarket.db OFF_DB=/data/off-catalog.db TRUST_PROXY=true JAVA_OPTS="-Xmx512m"
VOLUME /data
USER app
EXPOSE 8081
ENTRYPOINT ["/app/bin/server"]
