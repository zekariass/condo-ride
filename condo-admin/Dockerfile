# syntax=docker/dockerfile:1
# The staff console. Built by infra/deploy/images.sh. Reads CONDO_API_URL and STORAGE_PUBLIC_ORIGIN when it starts.
FROM node:24-bookworm-slim AS build
WORKDIR /src
ENV NEXT_TELEMETRY_DISABLED=1 NEXT_STANDALONE=1
COPY package.json package-lock.json ./
COPY scripts scripts
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY . .
# Built into the pages.
ARG NEXT_PUBLIC_MAP_STYLE_URL
RUN npm run build

FROM node:24-bookworm-slim
WORKDIR /app
ENV NODE_ENV=production NEXT_TELEMETRY_DISABLED=1 HOSTNAME=0.0.0.0 PORT=3100
COPY --from=build --chown=node:node /src/.next/standalone ./
COPY --from=build --chown=node:node /src/.next/static .next/static
COPY --from=build --chown=node:node /src/public public
USER node
EXPOSE 3100
CMD ["node", "server.js"]
