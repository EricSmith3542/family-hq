# The settings are built in, not mounted, so that Docker replaces the running service
# whenever they change. With a mounted file, it would keep using the old ones.
FROM journeyapps/powersync-service:1.32.4
COPY service.yaml streams.yaml /config/
