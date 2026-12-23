# -- Stage 1: Build Next.js
FROM docker.io/library/node:24.24-alpine AS build-step

WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .

# Build-time env: backend is reached via Docker network hostname
ARG NEXT_PUBLIC_GRAPHQL_ENDPOINT=http://comics-api:8888/graphql
ENV NEXT_PUBLIC_GRAPHQL_ENDPOINT=$NEXT_PUBLIC_GRAPHQL_ENDPOINT

# What the About dialog shows, passed by utils/build.sh. Next inlines NEXT_PUBLIC_* values here, so they can't be set at run time
ARG VERSION=
ARG GIT_COMMIT=
ARG GIT_BRANCH=
ENV NEXT_PUBLIC_BUILD_VERSION=$VERSION \
    NEXT_PUBLIC_BUILD_COMMIT=$GIT_COMMIT \
    NEXT_PUBLIC_BUILD_BRANCH=$GIT_BRANCH

RUN NEXT_PUBLIC_BUILD_TIME="$(date -u +%Y-%m-%dT%H:%M:%SZ)" npm run build

# -- Stage 2: Run with Node
FROM docker.io/library/node:24.24-alpine

WORKDIR /app

# Create non-root user
RUN addgroup --system --gid 1001 nodejs && \
    adduser --system --uid 1001 nextjs

# Copy the standalone output and static assets
COPY --from=build-step --chown=nextjs:nodejs /app/.next/standalone ./
COPY --from=build-step --chown=nextjs:nodejs /app/.next/static ./.next/static
COPY --from=build-step --chown=nextjs:nodejs /app/public ./public

USER nextjs

ENV NODE_ENV=production
ENV PORT=8080
# Bind to all interfaces. Without this, Docker sets HOSTNAME to the container
# hostname (e.g. comics-ui), which Next.js standalone uses as its bind address
# — leaving localhost unreachable and breaking the HEALTHCHECK below.
ENV HOSTNAME=0.0.0.0

EXPOSE 8080

# Use 127.0.0.1 explicitly: alpine's busybox wget resolves `localhost` to ::1
# (IPv6) first per /etc/hosts and does not fall back to IPv4, so it gets
# Connection refused against our IPv4-only bind on 0.0.0.0.
HEALTHCHECK --interval=30s --timeout=3s --start-period=30s \
  CMD wget -q --spider http://127.0.0.1:8080/api/health || exit 1

CMD ["node", "server.js"]
