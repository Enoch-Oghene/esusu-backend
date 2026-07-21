# Monitoring & Alerting

Operational runbook for observing a running Esusu backend, defined in Phase 13 (spec §15). Sibling to `DEPLOYMENT.md`; that file covers how to ship the app, this one covers how to know whether the app is healthy after it's shipped.

Authoritative source for metric names is `EsusuMetrics.java`. Alert thresholds below are starting points — tune from real traffic.

---

## Scrape endpoint

`GET /actuator/prometheus` — Prometheus text format, exposes:

- Boot's built-in metrics (JVM heap/GC/threads, HTTP request timers, HikariCP pool, Redis latency, Logback events)
- Custom business counters from `EsusuMetrics`

Every metric is tagged with `application=esusu-backend` and `environment=<active profile>` so a single Prometheus instance can scrape sandbox + live and dashboards can slice by env.

The endpoint is behind Spring Security — Prometheus needs credentials (basic auth for a dedicated scrape user, or a network policy limiting access to the scraper's source IP). `/actuator/health` and `/actuator/info` are public for load balancer probes.

---

## Custom business metrics

All names live under the `esusu.` prefix. Tag values are constrained by `EsusuMetrics.sanitize` — low-cardinality bounded enums only, no user IDs or free-text.

### Webhook pipeline

| Metric | Tags | Meaning | Watch for |
|---|---|---|---|
| `esusu.webhook.received` | `event_type` | Inbound Monnify envelopes received, any outcome | Sudden dip → Monnify-side incident; spike → replay or legit traffic |
| `esusu.webhook.signature_invalid` | — | HMAC verification failures | **Any non-zero rate is a security signal.** Either the shared secret rotated on one side, or something is spoofing traffic |
| `esusu.webhook.dead_letter` | `event_type` | Envelopes moved to DEAD_LETTER after retry exhaustion | **Any non-zero rate warrants an ops page** — these are transactions we couldn't process end-to-end |

### Auth pipeline

| Metric | Tags | Meaning | Watch for |
|---|---|---|---|
| `esusu.auth.login_attempt` | `outcome` (success \| invalid_credentials \| locked \| unverified \| device_mismatch) | Login attempts by outcome | Failure-rate ratio; sustained >20% suggests credential stuffing. `device_mismatch` is expected on user device changes but a spike could indicate token theft |
| `esusu.auth.lockout` | — | Per-phone lockouts triggered by Phase 11 counter | Spike + concentrated source IPs = brute-force campaign |
| `esusu.security.pin_failure` | `reason` (HEADER_MISSING \| MISMATCH \| LOCKED \| NOT_SET) | Transaction PIN check failures | Rising MISMATCH → user education gap or attack; rising LOCKED → users hitting the cap |
| `esusu.rate_limit.rejected` | `bucket` (auth \| webhook) | Requests rejected by Bucket4j | Sustained >0 → cap is too tight or attack in progress |

### Business events

| Metric | Tags | Meaning | Watch for |
|---|---|---|---|
| `esusu.contribution.processed` | `outcome` (success \| failure) | Contribution ingestion by outcome | Failure ratio; drift vs `webhook.received` reveals ingestion-side bugs |
| `esusu.loan.request` | `outcome` (approved \| rejected) | Loan request outcomes | Trend tracks trust-score-gated approval rates |
| `esusu.reconciliation.finding` | `kind` | Findings from the nightly reconciliation job | **Any non-zero rate = drift ops must investigate** |

---

## Health checks

`GET /actuator/health` (public, no auth):

- Aggregates DB (Postgres), Redis, disk space
- Returns `{"status":"UP"}` when all components are healthy
- Load balancers should treat non-200 as unhealthy

`GET /api/v1/health/db` (public) — DB-only reachability, used by the sandbox smoke test.

**Detailed component health** (`/actuator/health/db`, `/actuator/health/redis`) is authenticated — Phase 11 hardening kept full status hidden from anonymous callers.

---

## Recommended alerts

Alert names are suggestions; the RHS is the important part.

### Page immediately (P0)

```
# Any webhook signature failure is a security event
rate(esusu_webhook_signature_invalid_total[5m]) > 0

# Any dead-lettered webhook is stuck money
rate(esusu_webhook_dead_letter_total[5m]) > 0

# App down entirely
up{application="esusu-backend"} == 0

# Health check failing for >2 minutes
avg_over_time(actuator_health_status[2m]) < 1
```

### Wake someone up (P1)

```
# HTTP 5xx rate over 1% for 5min
sum(rate(http_server_requests_seconds_count{status=~"5.."}[5m]))
  / sum(rate(http_server_requests_seconds_count[5m])) > 0.01

# P99 latency over 500ms for 5min
histogram_quantile(0.99,
  sum(rate(http_server_requests_seconds_bucket[5m])) by (le)
) > 0.5

# DB pool saturated (>90% used for 5min)
avg_over_time(hikaricp_connections_active[5m])
  / avg_over_time(hikaricp_connections_max[5m]) > 0.9

# Login lockout rate spike (potential brute force)
rate(esusu_auth_lockout_total[5m]) > 0.1
```

### Investigate at leisure (P2)

```
# Rate limiter rejecting sustained traffic
rate(esusu_rate_limit_rejected_total[15m]) > 0.5

# Reconciliation findings piling up
rate(esusu_reconciliation_finding_total[1h]) > 0

# PIN mismatch spike (may be attack or UX issue)
rate(esusu_security_pin_failure_total{reason="mismatch"}[15m]) > 0.5

# JVM heap over 85% for 15min
sum(jvm_memory_used_bytes{area="heap"}) / sum(jvm_memory_max_bytes{area="heap"}) > 0.85
```

---

## SLO targets (draft — refine post-launch)

| SLI | Target | Measurement window |
|---|---|---|
| API availability | 99.5% | 30 days |
| API P99 latency (non-Monnify) | <300ms | 30 days |
| Webhook processing (received → LEDGER_POSTED) | 99.9% within 30s | 30 days |
| Loan disbursement round-trip | 99% within 60s | 30 days |

**Explicit non-SLOs** — anything routing through Monnify's own sandbox/live latency is not SLO-covered on our side. Monnify's uptime rolls up into "webhook processing" via how quickly they redeliver.

---

## Structured logging

Every log line carries the correlation ID from `X-Correlation-ID` (or a generated one) in the `%X{correlationId}` MDC slot. **Format is profile-dependent** (follow-up #4):

- `local` and `test` — human-readable pattern encoder (unchanged from Phase 11): `%d{...} [%thread] %-5level [%X{correlationId:-}] %logger{36} - %redacted%n`
- `sandbox` and `live` — JSON via Logback's `LogstashEncoder`, one object per line (NDJSON). Top-level fields: `@timestamp`, `level`, `logger_name`, `thread_name`, `message`, `application=esusu-backend`, `environment=<active profile>`, `correlationId` (MDC key promoted to top level).

The `%redacted` PII scrub converter runs on **both** paths — do not remove it from either or bank accounts / BVNs / phones will hit logs raw. On the JSON side it's wired via `<messagePattern>%redacted</messagePattern>` inside the `LogstashEncoder` block.

Example sandbox/live line:

```json
{"@timestamp":"2026-07-20T22:15:31.284Z","level":"INFO","logger_name":"c.e.b.auth.AuthService","thread_name":"http-nio-8080-exec-3","message":"Issued OTP for phone=***4321 via provider=logging-dev (ttl=300s)","application":"esusu-backend","environment":"sandbox","correlationId":"c9e3-...-2b1a"}
```

The `application` / `environment` pair mirrors the Micrometer tag pair on the metrics side, so a dashboard can join logs and metrics by the same slice keys.

---

## Runbook: common alert responses

### "Webhook signature invalid" firing
1. Check that `MONNIFY_WEBHOOK_SECRET` in the running env matches the Monnify dashboard.
2. Verify the source IP against the current allowlist (`esusu.webhook.monnify.allowlist.allowed-cidrs`).
3. If both match: pull raw request bodies from the past hour, verify signature calculation off-line.
4. If none of the above: assume attack, temporarily narrow the allowlist to Monnify's confirmed ranges only.

### "Webhook dead-letter" firing
1. `SELECT * FROM webhook_events WHERE status = 'DEAD_LETTER' ORDER BY updated_at DESC LIMIT 20;`
2. Group by `event_type` and last `error_message` to spot the pattern.
3. Common causes: Monnify sent a webhook for an unknown `payment_reference` (data-model drift), or a downstream service is throwing an unhandled exception.
4. Once the root cause is fixed, re-drive via the admin endpoint (see `HANDOFF-phase-11.md`).

### "Login lockout rate spike"
1. `SELECT COUNT(*), source_ip FROM audit_logs WHERE action = 'LOGIN_FAILED' AND created_at > NOW() - INTERVAL '15 minutes' GROUP BY source_ip ORDER BY COUNT(*) DESC LIMIT 20;`
2. If one IP dominates, add it to a temporary blocklist upstream (WAF / firewall).
3. If distributed: potential credential-stuffing campaign. Consider tightening `esusu.rate-limit.auth.capacity` temporarily.

### "P99 latency over 500ms"
1. Check `hikaricp_connections_pending` — DB pool exhaustion is the usual first cause.
2. Check per-endpoint latency: `http_server_requests_seconds` filtered by `uri`. If Monnify-touching endpoints dominate, verify Monnify's own latency (their status page + your Monnify Bearer token cache hit rate).
3. Check JVM GC pauses (`jvm_gc_pause_seconds`). Long stop-the-world pauses at these scales usually mean an accidental large-object allocation somewhere.
