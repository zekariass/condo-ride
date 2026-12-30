# The database with pgBackRest, for the server and for its backups. A change here: raise the number of the image in
# compose.yml and images.sh.
FROM imresamu/postgis:18-3.6.1-bookworm
RUN apt-get update && apt-get install -y --no-install-recommends pgbackrest ca-certificates && rm -rf /var/lib/apt/lists/*
COPY pgbackrest.conf /etc/pgbackrest/pgbackrest.conf
COPY backup-daily.sh /usr/local/bin/backup-daily.sh
# Instead of the image's own script, which adds extensions that nobody uses here.
RUN rm /docker-entrypoint-initdb.d/* && mkdir -p /backup /ssh && chown postgres:postgres /backup
COPY init.sh /docker-entrypoint-initdb.d/init.sh
