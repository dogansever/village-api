# Village private preview

The existing username-only login is intentionally preserved for private testing.
It does not prove account ownership. Do not publish this preview to the public
Internet until account authentication, room authorization, and WebSocket
authorization have been addressed.

Build both repositories locally. The server runs only the packaged API JAR and
static React files, with a separate PostgreSQL database and memory limits.
The UI sends API requests to its own origin rather than the legacy Render API.

From village-api, with village-ui next to it and Java 17 configured:

```sh
bash deploy/build-preview.sh /tmp/village-preview-release.tar.gz
```

The archive contains only the packaged application, static UI, Compose
configuration, and source revision manifest. Extract it into the server's
private Village deployment directory. Set random secret values in the server
only; both `VILLAGE_DB_PASSWORD` and `VILLAGE_JWT_SECRET` are required.
Use the same values on subsequent releases. Keep the .env file with mode 600.

```sh
docker compose -p village-preview --env-file .env -f compose.preview.yaml up -d --build
```

The only published port binds to 127.0.0.1 on the server. Use an SSH tunnel to
access the preview. The legacy Render database and checked-in development H2
files are excluded from the new deployment. Game data persists in the Village
PostgreSQL volume. A public DNS record, TLS route, production authentication,
automated release and tested backup/restore are separate publication steps.

On the shared Hetzner host, run `deploy/install-backup-integration.sh` as root
to add the Village database and deployment configuration to the existing
encrypted daily backup. It verifies the shared script before installing its
change and skips Village when the preview database is stopped. The existing
retention and encryption settings are retained.
