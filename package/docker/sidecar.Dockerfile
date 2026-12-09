# Multi-arch Dockerfile for the CloudDM Sidecar service.
# Build context expected layout:
#   <ctx>/cgdm-sidecar.tar.gz
#   <ctx>/shared/sidecar/{sidecar.properties,global_conf.properties,init.sh,checker.sh}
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

# CloudDM Sidecar Service Port (config: server.port)
ENV APP_WEB_PORT=8080
# Sidecar AK/SK/WSN (global_conf.properties)
ENV DM_CLIENT_AK=%APP_CLIENT_AK%
ENV DM_CLIENT_SK=%APP_CLIENT_SK%
ENV DM_CLIENT_WSN=%APP_CLIENT_WSN%
# CloudDM HA Service Name (config: clouddm.console.host)
ENV APP_SERVE_NAME=%APP_SERVE_NAME%
# Sidecar Service Port (config: clouddm.console.port)
ENV APP_SERVE_PORT=%APP_SERVE_PORT%

ADD cgdm-sidecar.tar.gz /root/
COPY shared/sidecar/sidecar.properties /docker-entrypoint-init/copy_sidecar.properties
COPY shared/sidecar/global_conf.properties /docker-entrypoint-init/copy_global_conf.properties
COPY shared/sidecar/init.sh /docker-entrypoint-init/init.sh
COPY shared/sidecar/checker.sh /root/cgdm/sidecar/bin/checker.sh
RUN chmod +x /docker-entrypoint-init/init.sh /root/cgdm/sidecar/bin/checker.sh \
    && rm -rf /root/cgdm/sidecar/logs \
    && mkdir -p /root/cgdm/sidecar/logs \
    && rm -f /root/cgdm/sidecar/conf/sidecar.properties \
    && rm -f /root/cgdm/sidecar/conf/global_conf.properties \
    && mkdir -p /root/default_conf \
    && cp -a /root/cgdm/sidecar/conf/. /root/default_conf/

ENTRYPOINT ["/docker-entrypoint-init/init.sh"]
WORKDIR /root
