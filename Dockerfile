# Production image for Dokku (git push dokku main). Local dev does not need it:
#   ./build.sh && cd server && lein run
# Try the exact deploy image locally:
#   docker build -t midnight-alley . && docker run --rm -p 8080:5000 midnight-alley

# ---- 1. Rust client -> wasm (same as build.sh) ------------------------------
# Pinned to the Rust used for local builds. rust:1 (floating) moved on to a release whose linker
# rejects the undefined JS imports (ws_connect, js_*) that macroquad/quad-net get from the page.
FROM rust:1.92 AS wasm
RUN rustup target add wasm32-unknown-unknown
WORKDIR /src/client
# dependencies first, so source edits don't re-download and rebuild them
COPY client/Cargo.toml client/Cargo.lock ./
RUN mkdir src && echo 'fn main() {}' > src/main.rs \
 && cargo build --release --target wasm32-unknown-unknown \
 && rm -rf src
COPY client/ ./
# the stub build above must not look newer than the real source
RUN touch src/main.rs && cargo build --release --target wasm32-unknown-unknown

# ---- 2. Clojure server -> uberjar -------------------------------------------
FROM clojure:temurin-21-lein AS jar
WORKDIR /src/server
COPY server/project.clj ./
RUN lein deps
COPY server/src ./src
RUN lein uberjar

# ---- 3. Runtime --------------------------------------------------------------
FROM eclipse-temurin:21-jre
RUN useradd --system --create-home --uid 1001 app
WORKDIR /app
COPY --from=jar /src/server/target/midnight-alley.jar ./midnight-alley.jar
# page + vendored JS, then the wasm and textures (the SVG sources stay out), as in build.sh
COPY server/public/index.html ./public/index.html
COPY server/public/js ./public/js
COPY --from=wasm /src/client/target/wasm32-unknown-unknown/release/client.wasm ./public/client.wasm
COPY client/assets ./public/assets
RUN rm -rf ./public/assets/_source && chown -R app:app /app
USER app

# core.clj reads PORT and PUBLIC_DIR.
# No EXPOSE on purpose: Dokku proxies an EXPOSEd port on that same host port (http:5000:5000), but for a
# Dockerfile without EXPOSE it defaults to http:80:5000 (+ https:443:5000 with SSL), which is what we want.
ENV PORT=5000 PUBLIC_DIR=/app/public
CMD ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/midnight-alley.jar"]
