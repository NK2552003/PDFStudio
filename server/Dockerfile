# syntax=docker/dockerfile:1.7

# ---------------------------------------------------------------------------
# Stage 1: Build minimal Apache-2.0 OFDRW CLI wrapper (Java 17)
# ---------------------------------------------------------------------------
FROM maven:3.9.9-eclipse-temurin-17-alpine AS ofdrw-builder
WORKDIR /build
COPY ofdrw-cli/pom.xml .
COPY ofdrw-cli/src ./src
RUN mvn -B -q clean package -DskipTests

# ---------------------------------------------------------------------------
# Stage 2: Build Python virtual environment with pinned dependencies
# ---------------------------------------------------------------------------
FROM python:3.11.11-slim-bookworm AS py-builder
WORKDIR /wheels
COPY requirements.txt .
RUN python3 -m venv /opt/venv \
    && /opt/venv/bin/pip install --no-cache-dir --upgrade pip==24.3.1 \
    && /opt/venv/bin/pip install --no-cache-dir -r requirements.txt

# ---------------------------------------------------------------------------
# Stage 3: Minimal hardened runtime image
# ---------------------------------------------------------------------------
FROM python:3.11.11-slim-bookworm AS runtime

ENV DEBIAN_FRONTEND=noninteractive \
    PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PATH="/opt/venv/bin:${PATH}" \
    TEMP_ROOT="/tmp/pdftools-jobs" \
    OFDRW_JAR="/opt/ofdrw/ofdrw-cli.jar"

# Install pinned system converters + broad multilingual & MS metric-compatible fonts
RUN apt-get update && apt-get install -y --no-install-recommends \
      libreoffice-core-nogui \
      libreoffice-writer-nogui \
      libreoffice-calc-nogui \
      libreoffice-impress-nogui \
      libreoffice-draw-nogui \
      ghostscript \
      qpdf \
      openjdk-17-jre-headless \
      fontconfig \
      fonts-noto-core \
      fonts-noto-cjk \
      fonts-noto-ui-core \
      fonts-noto-extra \
      fonts-liberation2 \
      fonts-dejavu-core \
      fonts-crosextra-carlito \
      fonts-crosextra-caladea \
      fonts-urw-base35 \
      ca-certificates \
    && fc-cache -f \
    && apt-get purge -y --auto-remove \
    && rm -rf /var/lib/apt/lists/* /tmp/* /var/tmp/*

# Copy Python venv, OFDRW fat JAR, and application source
COPY --from=py-builder /opt/venv /opt/venv
COPY --from=ofdrw-builder /build/target/ofdrw-cli-1.0.0-shaded.jar /opt/ofdrw/ofdrw-cli.jar
WORKDIR /srv/pdftools
COPY app ./app

# Custom operator fonts mount point (documented in server/README.md)
RUN mkdir -p /usr/local/share/fonts/custom /tmp/pdftools-jobs \
    && groupadd --gid 10001 converter \
    && useradd --uid 10001 --gid converter --home-dir /tmp/pdftools-jobs --shell /usr/sbin/nologin converter \
    && chown -R converter:converter /srv/pdftools /tmp/pdftools-jobs /opt/ofdrw

USER 10001:10001

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
  CMD python3 -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8080/v1/health', timeout=3)" || exit 1

CMD ["uvicorn", "app.main:create_app", "--factory", "--host", "0.0.0.0", "--port", "8080", "--no-access-log", "--timeout-keep-alive", "30"]
