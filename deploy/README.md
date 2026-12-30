# Village private preview

The preview uses password accounts, username-only guest creation, and recovery
with a user-defined hint and separately hashed recovery answer (entered as plain text with autofill disabled). Registered
users and guests receive random, server-revocable sessions remembered in the
browser until logout or reset. Old username-only JWT sessions are no longer
accepted. The legacy unauthenticated WebSocket and direct action routes are
disabled; the current game UI uses authenticated HTTP polling. Public access uses the separate Compose override, a Caddy TLS route, and rate-limited authentication at the trusted reverse proxy.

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
only; `VILLAGE_DB_PASSWORD` is required.
Use the same values on subsequent releases. Keep the .env file with mode 600.

```sh
docker compose -p village-preview --env-file .env -f compose.preview.yaml up -d --build
```

The only published port binds to 127.0.0.1 on the server. Use an SSH tunnel to
access the preview. The legacy Render database and checked-in development H2
files are excluded from the new deployment. Game data persists in the Village
PostgreSQL volume. A public DNS record and TLS route are required for publication. Automated release and tested full restore remain separate operational steps.

On the shared Hetzner host, run `deploy/install-backup-integration.sh` as root
to add the Village database and deployment configuration to the existing
encrypted daily backup. It verifies the shared script before installing its
change and skips Village when the preview database is stopped. The existing
retention and encryption settings are retained.


## Public access on the shared host

After the DNS A record for village.korunight.com points to the Hetzner server,
apply the public override with the existing preview database and secrets:

```sh
docker compose -p village-preview --env-file .env -f compose.preview.yaml -f compose.public.yaml up -d --build ui
```

The UI joins the shared Caddy network with alias village-app. The API and
database remain on the internal network; the local port remains bound to
127.0.0.1 for authenticated SSH diagnostics. Caddy terminates HTTPS and sends
requests to village-app:80. Nginx trusts the verified shared network CIDR
172.19.0.0/16 for Caddy's forwarded IP. Update that CIDR if the network is
recreated with a different range. Login, registration, guest creation and
recovery are rate-limited by original client IP and globally.

The 4 GB shared host uses a 1 GB swap file for short memory spikes; keep the
existing per-service memory limits and monitor available RAM. No additional
public database or API port is exposed.

Room QR invitations use a random capability in the URL fragment. Members can
retrieve the invitation, and the owner can rotate it. The invite guest creation
and room admission share a transaction and room lock. The regular join, phase
and deletion paths use the same room lock. A full or active room accepts only
existing members; new participants must wait for an available slot. Invitation
API requests carry the capability in the body and have a separate shared-Wi-Fi
rate limit.


## Superadmin

Superadmin authority is stored on the existing registered account, independent
of a person's chosen username and ordinary game ownership. Account registration
and guest creation never grant the role. The management console lists account
and room summaries, closes rooms, revokes other users' sessions, and removes
accounts after they have left visible rooms. Removed accounts are anonymized,
their credentials erased and sessions revoked; historical game references
remain intact. The superadmin cannot remove or revoke their own account here.
Only a trusted database operator may provision the initial superadmin.
