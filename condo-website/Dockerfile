# syntax=docker/dockerfile:1
# The public website. Built by infra/deploy/images.sh. Its settings (README) are built into the pages: one image for
# each environment.
FROM node:24-bookworm-slim AS build
WORKDIR /src
ENV NEXT_TELEMETRY_DISABLED=1 NEXT_STANDALONE=1
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY . .
ARG NEXT_PUBLIC_SITE_URL
ARG NEXT_PUBLIC_API_URL
ARG NEXT_PUBLIC_APP_STORE_URL
ARG NEXT_PUBLIC_PLAY_STORE_URL
ARG NEXT_PUBLIC_CONTACT_EMAIL
ARG NEXT_PUBLIC_CONTACT_PHONE
# Without them the pages would point at localhost.
# Git keeps no empty folder, so public is missing while there is nothing in it.
RUN mkdir -p public && test -n "$NEXT_PUBLIC_SITE_URL" && test -n "$NEXT_PUBLIC_API_URL" && npm run build

FROM node:24-bookworm-slim
WORKDIR /app
ENV NODE_ENV=production NEXT_TELEMETRY_DISABLED=1 HOSTNAME=0.0.0.0 PORT=3101
COPY --from=build --chown=node:node /src/.next/standalone ./
COPY --from=build --chown=node:node /src/.next/static .next/static
COPY --from=build --chown=node:node /src/public public
USER node
EXPOSE 3101
CMD ["node", "server.js"]
