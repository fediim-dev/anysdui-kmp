# Studio & Self-Hosted Pro with Docker

> **Trying Studio right away?** You do not need Docker or any local setup to explore the visual editor and AI screen builder — launch the **[Live Hosted BYOK Studio Demo](https://studio.anysdui.dev)** directly in your browser using your own Gemini, Anthropic, or OpenAI API key.

The Docker deployment (`anysdui-server` and `anysdui-web`) is part of **Self-Hosted AnySDUI Studio Pro** for teams deploying the Playground server, collaborative pairing rooms, share links, and AI helper inside their own infrastructure or VPC. See [Studio Cloud & Self-Hosted Pro Pricing](https://anysdui.dev/pricing.html) for licensing and registry access.

## Running Self-Hosted Studio Containers

Once licensed, `ghcr.io/fediim-dev/anysdui-server` and `ghcr.io/fediim-dev/anysdui-web` run cleanly via Docker Compose with no checkout of the Studio source required. Images target `linux/amd64` (on Apple Silicon / arm64 hosts, Docker Desktop provides emulation; on Linux arm64 hosts, register QEMU through binfmt first).

1. Authenticate to your licensed container registry (`docker login ghcr.io`) and place your deployment `compose.yaml` and `.env.example` in an empty folder.
2. Copy `.env.example` to `.env` and adjust any optional settings:

   ```bash
   cp .env.example .env
   docker compose up -d
   ```

3. Open `http://localhost:8082` for the web Studio; the server answers on port `8081`.

`compose.yaml` mounts three persistent volumes: `playground-data` (room files), `library-data` (published screen library and images), and `db-data` (tokens and database state).

## Configuration

Every setting in `.env.example` is optional. A blank value keeps the built-in default (except `AI_TRUSTED_PROXY`, `DATABASE_URL`, and `PLAYGROUND_CATALOGS_DIR`, which fall back to the defaults in `compose.yaml`; to unset one of those three, use `compose.override.yaml`). The server reads vendored catalogs from `PLAYGROUND_CATALOGS_DIR` and defaults to SQLite on `db-data`. Flow push and screen library publishing require a push token: see Playground server.

| Variable | Effect | Default | Details |
|---|---|---|---|
| `TYPESAFE_API_KEY`, `GEMINI_API_KEY`, `ANTHROPIC_API_KEY`, `OPENAI_API_KEY` | Server AI helper keys | unset | AI helper |
| `AI_DAILY_BUDGET_USD` | Daily cap in USD on server-key spend | unset | AI helper |
| `AI_TRUSTED_PROXY` | Honor `X-Forwarded-Proto` when behind a TLS proxy | `false` (`compose.yaml`) | Proxy topologies |
| `DATABASE_URL` | JDBC URL (`sqlite` or `postgresql`) | `jdbc:sqlite:data/db/anysdui.db` (`compose.yaml`) | Server database |
| `PLAYGROUND_CATALOGS_DIR` | Folder of `*-catalog.json` files | `/app/contract/catalogs` (`compose.yaml`) | Server settings |
| `SERVER_PORT`, `WEB_PORT` | Host port bindings | `8081`, `8082` | `compose.yaml` |
| `PLAYGROUND_ALLOWED_ORIGINS` | Browser CORS & editor-socket origin allow-list (set literally in `compose.yaml`) | `http://localhost:8081,http://localhost:8082,*` | Browser Origins |

### Container Hardening

Both images run as non-root (`anysdui`, UID/GID `10001`), mount a read-only root filesystem, drop all Linux capabilities (`cap_drop: ALL`), enable `no-new-privileges`, allocate a 64 MB `tmpfs` at `/tmp`, and persist mutable state strictly in the mounted volumes.

### Backups

Stop the server before archiving each volume so SQLite WAL/SHM and room snapshots stay consistent:

```bash
docker compose stop server
for v in playground-data library-data db-data; do
  docker run --rm -v "<project>_$v:/data" -v "$PWD:/backup" alpine \
    tar czf "/backup/$v.tar.gz" -C /data .
done
docker compose start server
```

While the server runs, `db-data` also holds the SQLite driver's extracted native library (removed cleanly on stop). Store archives securely: `db-data` contains token hashes and `library-data` contains organization screens.

### External PostgreSQL

To share a managed PostgreSQL instance instead of local SQLite, set `DATABASE_URL`, `DATABASE_USER`, and `DATABASE_PASSWORD` in `.env`. Schema migrations apply automatically on first use (Server database).

### TLS and Reverse Proxy

Terminate TLS at a reverse proxy in front of the Studio containers when exposing BYOK or token-protected routes outside localhost:

```bash
# .env
SERVER_PORT=127.0.0.1:8081
WEB_PORT=127.0.0.1:8082
AI_TRUSTED_PROXY=true
```

Then narrow `PLAYGROUND_ALLOWED_ORIGINS` via `compose.override.yaml` to your exact Studio HTTPS origin, and see Proxy topologies for header requirements.
