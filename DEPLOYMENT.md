# Deployment Guide

This file covers the sandbox-to-live cutover for the Esusu backend, plus operational tasks that don't fit inside the API surface. Referenced from `README.md` and from a number of source-level comments (e.g. `AdminPromoteController`, `SecurityConfig`, `CryptoProperties`).

The build spec `§2` cutover checklist is the authoritative source; this file expands the parts that need concrete SQL / commands.

---

## Sandbox to live cutover — checklist

Run through these in order. Nothing here is reversible without downtime; treat it as a deployment run-book.

1. **Rotate Monnify keys.** In the dashboard (Developers > API Keys & Contracts), switch from test to LIVE `apiKey` / `secretKey`. Note the `contractCode`.
2. **Update environment.** In the live profile's env vars, set:
   - `MONNIFY_API_KEY`, `MONNIFY_SECRET_KEY`, `MONNIFY_CONTRACT_CODE` — from step 1
   - `MONNIFY_BASE_URL=https://api.monnify.com`
   - `MONNIFY_WEBHOOK_SECRET` — generate fresh
   - `ESUSU_CRYPTO_KEY` — 32-byte base64 (openssl rand -base64 32). Rotating this in the future requires a `v2:` envelope path (see `CryptoService.VERSION_PREFIX`).
   - `JWT_SECRET` — fresh 64-char value
3. **Confirm disbursement IP whitelisting** with Monnify (`[email protected]`) for the production server's static egress IP. Live disbursements are disabled until this is done.
4. **Populate webhook IP allowlist.** In live YAML, set `esusu.webhook.monnify.allowlist.enabled: true` and `allowed-cidrs` from Monnify's confirmed source ranges.
5. **Point the webhook URL** in the Monnify dashboard to the production endpoint. Rotate the shared secret to match `MONNIFY_WEBHOOK_SECRET`.
6. **Run the full sandbox smoke suite one final time.**
7. **Flip the active Spring profile** from `sandbox` to `live`.
8. **Refresh cached bank list** by hitting the Get Banks endpoint against live.
9. **Provision the first live ADMIN** — see below.

---

## Live admin provisioning

Phase 11 introduced a proper `ADMIN` role. In sandbox this is bootstrapped via the diagnostics endpoint `POST /api/v1/diagnostics/promote-admin`, but that controller is `@Profile("sandbox")` and does not exist in live. Provisioning the first live admin is a manual database operation, deliberately — HTTP-driven admin escalation is not something we want reachable from the internet even to authenticated users.

**Steps:**

1. The person who will be admin registers via the normal signup flow, completes OTP verification, and logs in at least once so their `users` row exists with `is_verified=TRUE`. Note their phone number (call it `+234800XXXXXXX`).
2. Ops with database access runs the SQL below. Verify against the phone you noted, NOT any other field, so a typo doesn't promote a random adjacent row.

```sql
-- Confirm the target row is who you think it is:
SELECT id, phone, kyc_tier, role, is_verified, created_at
  FROM users
 WHERE phone = '+234800XXXXXXX';

-- Promote (only after the SELECT above shows the right person):
UPDATE users
   SET role = 'ADMIN',
       updated_at = NOW()
 WHERE phone = '+234800XXXXXXX'
   AND role = 'USER';         -- guard against double-promotion / demotion races
```

3. The newly-promoted admin **must log out and log back in** to receive a fresh JWT that carries `role=ADMIN` in the claim. The current access token snapshotted the pre-promotion role and won't unlock admin endpoints until it expires (15 min access TTL).

**Demoting an admin** is the same shape:

```sql
UPDATE users
   SET role = 'USER',
       updated_at = NOW()
 WHERE phone = '+234800XXXXXXX'
   AND role = 'ADMIN';
```

Note that demotion is soft — the previous admin's access token still grants `ROLE_ADMIN` until it expires. For an immediate demotion, ALSO revoke their refresh token via Redis (`DEL esusu:refresh:<jti>` — jti is the refresh token id from `RefreshTokenStore`), which forces them to re-authenticate and receive a `role=USER` token on next login.

---

## Running the test suite

Two test suites, addressed with two different Maven goals:

- **`mvn test`** — unit tests only. Fast (< 30s), no external dependencies. Runs on any machine with Java 21 and does not require Docker.
- **`mvn verify`** — unit tests + integration tests. Requires Docker Desktop running (the Testcontainers-backed integration tests spin up Postgres and Redis containers). First run takes 1-2 minutes as images pull.

The spec's Phase 12 smoke test target is `mvn test` — the fast one — so a CI machine without Docker still gets meaningful test coverage. Integration tests belong in a CI stage that DOES have Docker.

---

## Pre-commit / packaging hygiene

Two conventions worth automating in CI (Phase 13 or ops):

- **PowerShell scripts must be pure ASCII.** Phase 11 hit this repeatedly: em-dashes, smart quotes, and Unicode arrows in comments break PS 5.1's parser because it reads `.ps1` files as Windows-1252 by default. Check with:

  ```bash
  LC_ALL=C grep -P '[^\x00-\x7F]' *.ps1 && echo "non-ASCII found" || echo "clean"
  ```

- **Never commit real Monnify/JWT/Crypto keys.** `.gitignore` excludes `application-sandbox.yml` and `application-live.yml`; only `*.example` files are in the repo. If a real key ends up committed, rotate it in the dashboard and force-push the removal.

---

## Container build & runtime (Phase 13)

The repo's `Dockerfile` is a two-stage build: JDK 21 for compilation, JRE 21 for runtime, non-root user, `HEALTHCHECK` hitting `/actuator/health`. Build:

```bash
docker build -t esusu-backend:$(git rev-parse --short HEAD) .
```

Tag both `:{git-sha}` and `:live` (or `:sandbox`) so a rollback is one image pull away rather than a rebuild. Never overwrite `:latest` on a live image — that guarantees you can't tell what's running.

**Required environment variables at runtime** (all mandatory in `live`):
- `SPRING_PROFILES_ACTIVE` — `sandbox` or `live`
- `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` — Postgres connection
- `SPRING_DATA_REDIS_HOST`, `SPRING_DATA_REDIS_PORT` — Redis connection
- `MONNIFY_API_KEY`, `MONNIFY_SECRET_KEY`, `MONNIFY_CONTRACT_CODE`, `MONNIFY_WEBHOOK_SECRET`, `MONNIFY_BASE_URL`
- `ESUSU_CRYPTO_KEY` — 32-byte base64 (openssl rand -base64 32)
- `JWT_SECRET` — >=64 chars, HS256 key

**Secret handling** — put every secret into your platform's secret manager (Kubernetes Secrets, AWS Secrets Manager, Vault, etc.), not into environment files on disk. The app reads only from process env; where those values come from is a platform decision, not an app decision.

---

## Zero-downtime deployment

The app is stateless (all state in Postgres + Redis), so a rolling deploy with N>1 replicas is safe. The tricky pieces are Flyway locks and the JWT secret.

**Flyway** acquires a `LOCK TABLE flyway_schema_history IN ACCESS EXCLUSIVE MODE` at boot when there are pending migrations. If two replicas boot simultaneously against the same Postgres, one waits for the other — this is by design. Downside: for a migration that touches a lot of rows, boot time on the migrator side can spike. Mitigation:
1. Run migrations from a dedicated one-off job that terminates once schema is up to date.
2. Set the app to `spring.flyway.enabled=false` in its runtime config so app pods never race.
3. Use `flyway migrate` from CI/CD before the app deploy.

**JWT secret rotation** — rotating `JWT_SECRET` invalidates every issued access + refresh token immediately. During a rotation window, both keys need to be accepted for the length of the refresh TTL (30 days at default). This isn't implemented in this codebase yet; if you need to rotate, budget a maintenance window for forced re-authentication, or add dual-key acceptance as a small extension.

**Recommended rollout for a normal deploy**:
1. CI/CD runs migrations from a Job pod against production DB.
2. Deploy new pods one at a time (`maxSurge: 1, maxUnavailable: 0`).
3. Load balancer routes traffic to a pod only after `/actuator/health` returns 200.
4. Once all replicas are green, decommission the old set.

---

## Rollback

Two paths depending on whether the failed deploy included a migration:

**No new migration (app-only rollback):** just redeploy the previous image tag. Sub-minute if the platform supports it.

**New migration ran** — Flyway migrations are forward-only by design, so a rollback is either:
- **Roll forward** — deploy a new migration that undoes the change. Usually safer.
- **Restore from backup** — see backups section below. Data loss between backup point and rollback is inevitable.

Never edit history by deleting `flyway_schema_history` rows or checksums; the next migration will refuse to run.

---

## Backups

Postgres backups are outside the app's scope, but the deployment must set them up. Recommended baseline:

- **Continuous WAL archiving** to durable object storage (S3, GCS). Point-in-time recovery to any second in the retention window.
- **Nightly full snapshots** with 30-day retention. Restore drill quarterly (an untested backup is not a backup).
- **Off-region replicas** or at minimum off-region snapshot copies for DR.

Redis is a cache — Bucket4j counters, Monnify Bearer token cache, refresh token store. Losing Redis at once means: users need to re-authenticate, rate limit counters reset (mostly a favour to legitimate users), and Monnify auth re-fetches on next need. There's no critical Redis state that requires backup.

RabbitMQ — not used in this codebase (RabbitMQ is provisioned in `docker-compose.yml` for future use but no code consumes it). Nothing to back up.

---

## Verifying a healthy deploy

Post-deploy smoke check (30 seconds, no test data required):

```bash
# Public: no auth needed
curl -f https://<host>/actuator/health              # {"status":"UP"}
curl -f https://<host>/api/v1/health/db             # {"status":"UP"}

# Authenticated (Prometheus scrape user)
curl -f -u prom:$PROM_PW https://<host>/actuator/prometheus | grep esusu_

# Verify response hardening is on
curl -sI https://<host>/actuator/health | grep -E "X-Content-Type-Options|Strict-Transport-Security|X-Frame-Options"
```

If any of these fail, do not accept the deploy — roll back before touching anything else.

---

## Structured logging (sandbox + live)

Follow-up #4 switched sandbox and live to JSON output (one NDJSON object per line) via Logback's `LogstashEncoder`. `local` and `test` keep the human-readable pattern encoder — see `MONITORING.md` § Structured logging for the field list.

**Sanity check post-deploy:**

```bash
# Every log line should be valid JSON. On the host / container:
kubectl logs deploy/esusu-backend --tail=5 | jq -c 'keys[]'
# Expect: ["@timestamp","application","correlationId","environment","level","logger_name","message","thread_name",...]

# Confirm the environment tag matches the profile you deployed:
kubectl logs deploy/esusu-backend --tail=1 | jq -r '.environment'
# Expect: sandbox   (or   live)
```

**PII scrub is preserved on the JSON path** via `<messagePattern>%redacted</messagePattern>` inside the `LogstashEncoder` block in `logback-spring.xml`. If a future change to that file drops the `%redacted` reference, BVN/NIN/phone/account numbers will hit logs raw — treat that as a blocking regression, not a nit.

**Log ingestion:** The custom fields `application=esusu-backend` and `environment=<profile>` mirror the Micrometer tag pair on `/actuator/prometheus`, so a Loki/ELK dashboard can filter logs by the same slice keys as metrics dashboards. `correlationId` is a top-level field (not nested under `mdc`), so a query like `{application="esusu-backend"} | json | correlationId="abc..."` works directly.
