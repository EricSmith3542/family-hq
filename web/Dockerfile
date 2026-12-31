FROM node:24-slim AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci
COPY . .
RUN npm run build

FROM caddy:2
COPY Caddyfile /etc/caddy/Caddyfile
COPY --from=build /app/dist /srv
USER nobody
HEALTHCHECK --interval=5s --timeout=3s --start-period=10s --start-interval=1s \
  CMD wget -q -O /dev/null --header "Host: $APP_HOST" http://127.0.0.1:8000/
