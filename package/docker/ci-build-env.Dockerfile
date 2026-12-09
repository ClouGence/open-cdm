# Compile toolchain image for the GitLab CI package job.
#
# It is the daemonless counterpart of build-env.Dockerfile (used by Jenkins):
# the GitLab runner has no docker daemon, so this image carries only the
# compile toolchain — JDK 17 (backend), Node.js 22.22.1 (frontend) and the
# shell utilities package/package.sh needs. No docker CLI / buildx here;
# image building happens in separate BuildKit jobs instead.
#
# Only built for linux/amd64: the package job always runs on the runner's
# native builder host, and the compile outputs (jar / tgz / frontend assets)
# are architecture independent. The multi-arch work happens later, when the
# runtime images are assembled on the arch-specific base layers.
#
# Base image and the Node.js tarball come from China mirrors (m.daocloud.io /
# npmmirror): the runner network cannot reach docker.io or nodejs.org
# reliably — see the GitLab CI migration of platform/asset-manager for the
# same pattern.
FROM m.daocloud.io/docker.io/library/eclipse-temurin:17-jdk-noble

ARG DEBIAN_FRONTEND=noninteractive
ARG NODE_VERSION=22.22.1

# Swap the Ubuntu noble apt sources to the Aliyun mirror (deb822 layout).
RUN sed -i 's|https\?://archive.ubuntu.com|https://mirrors.aliyun.com|g; s|https\?://security.ubuntu.com|https://mirrors.aliyun.com|g' /etc/apt/sources.list.d/ubuntu.sources \
    && sed -i 's|https\?://archive.ubuntu.com|https://mirrors.aliyun.com|g; s|https\?://security.ubuntu.com|https://mirrors.aliyun.com|g' /etc/apt/sources.list 2>/dev/null || true \
    && apt-get update \
    && apt-get install -y --no-install-recommends bash findutils tar gzip xz-utils git curl ca-certificates \
    && rm -rf /var/lib/apt/lists/*

# Node.js 22.22.1 exact version (matches frontend/AGENTS.md toolchain), from
# the npmmirror binary mirror. Node 官方二进制用 x64/arm64 命名，dpkg 输出 amd64。
RUN ARCH=$(dpkg --print-architecture) \
    && case "$ARCH" in \
         amd64) NODE_ARCH="x64" ;; \
         arm64) NODE_ARCH="arm64" ;; \
         *) NODE_ARCH="$ARCH" ;; \
       esac \
    && curl -fsSL "https://registry.npmmirror.com/-/binary/node/v${NODE_VERSION}/node-v${NODE_VERSION}-linux-${NODE_ARCH}.tar.xz" \
        -o /tmp/node.tar.xz \
    && tar -xJf /tmp/node.tar.xz -C /usr/local --strip-components=1 \
    && rm -f /tmp/node.tar.xz \
    && node -v && npm -v

ENV NODE_OPTIONS=--max-old-space-size=2048

WORKDIR /workspace

CMD ["bash"]
