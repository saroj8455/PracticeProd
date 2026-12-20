# syntax=docker/dockerfile:1
# ---------- build (Angular 17 needs Node 18.13+/20.x) ----------
FROM node:20-alpine AS build
WORKDIR /app
ENV NG_CLI_ANALYTICS=false
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY . .
RUN npx ng build --configuration production

# ---------- runtime: Nginx serves the SPA and proxies /api to the backend ----------
FROM nginx:1.27-alpine
# rendered by the image's envsubst step at start-up (values from the root .env via compose)
COPY docker/default.conf.template /etc/nginx/templates/default.conf.template
# writes assets/env.js from env vars at start-up (one image for every environment)
COPY docker/40-env-js.sh /docker-entrypoint.d/40-env-js.sh
# strip CRs: a Windows checkout must never break the entrypoint script
RUN sed -i 's/\r$//' /docker-entrypoint.d/40-env-js.sh && chmod +x /docker-entrypoint.d/40-env-js.sh
COPY --from=build /app/dist/frontend/browser /usr/share/nginx/html
EXPOSE 80
# 127.0.0.1, not localhost: busybox resolves localhost to ::1 and Nginx listens on IPv4 only
HEALTHCHECK --interval=10s --timeout=3s --retries=6 CMD wget -qO- http://127.0.0.1/ > /dev/null || exit 1
