# Multi-arch Dockerfile for the CloudDM Console service.
# Build context expected layout:
#   <ctx>/cgdm-console.tar.gz
#   <ctx>/shared/console/{console.properties,init.sh}
# CI overrides the base image with a mirror reachable from the builder network;
# the default targets the ClouGence public registry used for released images.
ARG BASE_IMAGE=cloudcanal-registry.cn-shanghai.cr.aliyuncs.com/clougence/eclipse-temurin:17-jre-noble
FROM ${BASE_IMAGE}

ARG DEBIAN_FRONTEND=noninteractive
# CI overrides the apt mirror with a China mirror reachable from the builder
# network; empty (default) keeps the upstream Ubuntu sources for local builds.
# Both hostnames are covered by replacing ubuntu.com: the amd64 flavour uses
# archive.ubuntu.com / security.ubuntu.com while arm64 uses ports.ubuntu.com.
ARG APT_MIRROR=

RUN if [ -n "$APT_MIRROR" ]; then \
        sed -i "s|//archive.ubuntu.com|//$APT_MIRROR|g; s|//security.ubuntu.com|//$APT_MIRROR|g; s|//ports.ubuntu.com|//$APT_MIRROR|g" /etc/apt/sources.list.d/ubuntu.sources; \
    fi \
    && apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates curl fontconfig tzdata vim \
    && rm -rf /var/lib/apt/lists/* \
    && mkdir -p /docker-entrypoint-init

# CloudDM Web Service Port (config: server.port)
ENV APP_WEB_PORT=8222
# CloudDM HA Service Name (config: clouddm.rsocket.dns)
ENV APP_SERVE_NAME=127.0.0.1
# Sidecar Service Port (config: clouddm.rsocket.console.port)
ENV APP_SERVE_PORT=8008
# metadata database; docker-compose should override these for packaged deployment
ENV DB_HOST=
ENV DB_PORT=3306
ENV DB_DATABASE=cdmgr
ENV DB_USERNAME=
# dmops reverse proxy; the alone image has no dmops, cluster manifests override these
ENV DMOPS_PROXY_ENABLED=false
ENV DMOPS_PROXY_BASE_URL=
ENV DMOPS_PROXY_ALLOWED_PATH=/v1/
ENV DMOPS_PROXY_IDENTITY_SECRET=

ADD cgdm-console.tar.gz /root/
COPY shared/console/console.properties /docker-entrypoint-init/copy_console.properties
COPY shared/console/init.sh /docker-entrypoint-init/init.sh
RUN chmod +x /docker-entrypoint-init/init.sh \
    && rm -rf /root/cgdm/console/logs \
    && mkdir -p /root/cgdm/console/logs \
    && rm -f /root/cgdm/console/conf/console.properties \
    && mkdir -p /root/default_conf \
    && cp -a /root/cgdm/console/conf/. /root/default_conf/

ENTRYPOINT ["/docker-entrypoint-init/init.sh"]
WORKDIR /root
