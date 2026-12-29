# Caddy, plus the part that proves to Let's Encrypt that we own the domain by adding a
# temporary DNS record at Cloudflare.
FROM caddy:2-builder AS build
RUN xcaddy build --with github.com/caddy-dns/cloudflare@v0.2.4

FROM caddy:2
COPY --from=build /usr/bin/caddy /usr/bin/caddy
COPY Caddyfile /etc/caddy/Caddyfile
RUN chown -R nobody /data
USER nobody
# Healthy only once the certificate works. The first one can take a few minutes.
HEALTHCHECK --interval=30s --timeout=5s --start-period=5m --start-interval=2s \
  CMD wget -q -O /dev/null "https://hq-test.$APP_DOMAIN/"
