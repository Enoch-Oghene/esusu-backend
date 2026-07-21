# Esusu Backend

**Production-grade Java 21 / Spring Boot backend for a digital ajo / group-savings platform for the Nigerian market — implementing every feature category from Monnify's official Hackathon Feature Cheat Sheet.**

Built for the [Monnify API Conf Hackathon 2026](https://monnify.com).

---

![Java](https://img.shields.io/badge/Java-21-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3.5-brightgreen)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-blue)
![Redis](https://img.shields.io/badge/Redis-7-red)
![Tests](https://img.shields.io/badge/Tests-47%20passing-brightgreen)
![Migrations](https://img.shields.io/badge/Flyway-18%20migrations-blue)
![License](https://img.shields.io/badge/License-Proprietary-lightgrey)

---

## What is Esusu?

"Ajo" or "esusu" is Nigeria's centuries-old rotating savings tradition — members contribute on a schedule and take turns receiving the pooled payout. It's a multi-billion-naira informal economy that still runs on notebooks, WhatsApp chases, and cash-in-envelope payouts. Trust breaks at scale. Savings histories generate no financial trail. Disputes are common.

Esusu digitizes it end-to-end — automated contributions, KYC-gated tiers, savings-backed micro-loans, and rotating payouts — treating money like money rather than like text.

The [Esusu frontend](https://github.com/Enoch-Oghene/esusu-frontend) is a responsive, installable React 18 PWA covering every user journey.

---

## Monnify integration coverage

Esusu implements **every feature category** from Monnify's official Hackathon Feature Cheat Sheet:

### 1. Payment Collection
- **Checkout API** — hosted payment widget for one-off contributions
- **Customer Reserved Accounts** — permanent NUBAN per user and per group for direct bank-transfer contributions
- **Dynamic & Static Invoices** — trackable ad-hoc contribution requests with expiry
- **Card Tokenization** — one-tap repeat contributions
- **Direct Debit Mandates** — auto-collect on due dates, also used for loan repayments
- **Offline Pay-ins (Moniepoint Agents)** — cash contributions at any POS, with the mandatory Payer Verification endpoint wired per Monnify's Pro-Tip #2

### 2. Payouts & Disbursements
- **Single Transfers** — individual rotating payouts to banked recipients
- **Bulk Transfers** — split payouts across multiple recipients in one atomic call
- **Paycode API** — 10-digit cash pickup codes for unbanked recipients

### 3. Advanced Settlement Tools
- **Transaction Splitting / SubAccount** — platform fee auto-deducted at contribution time, so members always see exactly what they'll receive
- **Refunds API** — early-exit and group-cancel refunds

### 4. Identity & Verification
- **Verification APIs** — BVN, NIN, Name Enquiry — powering KYC tier gating

### 5. Value Added Services
- **Bills Payment API** — airtime, data, electricity, cable from group wallet, with mandatory pre-payment validation

### Plus the supporting surface
- **Auth API** — Bearer token acquisition with Redis-cached lifecycle
- **Wallets API** — segregated group balances at the provider level
- **Settlement API** — track when collected funds actually settle
- **Get Banks API** — cached bank list, every code validated on transfer
- **Webhooks** — HMAC-signed, IP-whitelisted, persisted before processing, idempotent, with dead-letter queue for failures (per Pro-Tip #1: webhook-first, not polling)

---

## Production-grade engineering

This isn't a prototype. It's built to hold real users' money.

- **Idempotency** on every payment-initiating request (Redis-cached keys + unique DB constraints on Monnify references)
- **Optimistic locking** on every money-touching entity via `@Version`
- **Append-only ledger** — every money movement recorded, nothing hard-deleted
- **PII encryption** — BVN, NIN, phone numbers field-level encrypted via a JPA `AttributeConverter`
- **PII scrubbing** — custom Logback converter (`%redacted`) runs on both text and JSON log output paths
- **Nightly reconciliation** — internal ledger compared against Monnify's transaction records; discrepancies surfaced for manual review, never silently auto-corrected
- **Rate limiting** — Bucket4j + Redis on all auth and payment endpoints
- **Structured JSON logging** — via `LogstashEncoder` in production, correlation IDs on every request via MDC, human-readable pattern in `local` / `test`
- **Prometheus metrics** — 8 custom counters at `/actuator/prometheus` for auth, contribution, payout, webhook, reconciliation, loan flows
- **47 unit tests + Testcontainers integration tests** — real Postgres and Redis, not mocks
- **18 versioned Flyway migrations** — schema is code-controlled, never Hibernate auto-DDL in prod
- **One-config sandbox-to-live cutover** — Spring profile flip + credentials swap, no code changes

Built across 13 sequential phases plus 4 hardening follow-ups.

---

## Tech stack

| Layer | Choice |
|---|---|
| Language / Framework | Java 21 + Spring Boot 3.3.5 |
| Database | PostgreSQL 16 (ACID; financial state doesn't belong in NoSQL) |
| Migrations | Flyway (18 versioned migrations) |
| Cache / Token store | Redis 7 (Monnify Bearer token, idempotency keys, rate-limit counters, refresh-token whitelist) |
| Queue | RabbitMQ (async webhook processing, contribution reminders) |
| Security | Spring Security + JJWT (HS256), BCrypt, method-level `@PreAuthorize` |
| Rate limiting | Bucket4j 8 + Redis |
| Metrics | Micrometer + Prometheus |
| Logging | Logback with Logstash JSON encoder (sandbox/live), pattern encoder (local/test), `%redacted` PII scrub on both |
| Testing | JUnit 5, Mockito, Testcontainers (Postgres + Redis) |
| Build | Maven, Docker + Docker Compose |
| API docs | springdoc-openapi at `/swagger-ui.html` |

---

## Quick start

### Prerequisites
- Java 21 (JDK)
- Docker Desktop
- `curl` and `jq` for the smoke tests

### Boot the stack

```bash
# 1. Start local infra (Postgres 5490, Redis 6390, RabbitMQ 5680)
docker compose up -d

# 2. Boot the app under the local profile (uses no-op Monnify stubs)
SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run
```

Windows PowerShell:

```powershell
docker compose up -d
$env:SPRING_PROFILES_ACTIVE = "local"
.\mvnw.cmd spring-boot:run
```

The `local` profile seeds 3 users, 1 rotating group, 6 contributions across 2 cycles, and 1 completed payout — so a fresh boot has data to explore.

**Seeded credentials:**
- `+2348010000001 / Password123!` — Alice (TIER_3, ADMIN, creator)
- `+2348010000002 / Password123!` — Bob (TIER_2, member)
- `+2348010000003 / Password123!` — Carol (TIER_1, member)

### Verify

```bash
curl -s http://localhost:8080/actuator/health         # {"status":"UP"}
curl -s http://localhost:8080/api/v1/health/db        # {"status":"UP","tables":24,...}
```

Full interactive API docs at [http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html) — every endpoint documented via `springdoc-openapi`.

### Testing

```bash
# Unit tests (surefire, no Docker required) — 47/47
./mvnw test

# Full integration tests (failsafe + Testcontainers, Docker required)
./mvnw verify
```

### Sandbox mode (real Monnify sandbox)

1. Create a Monnify merchant account at [app.monnify.com](https://app.monnify.com)
2. Get your sandbox API key, secret, and contract code from Developers → API Keys & Contracts
3. Copy `application-sandbox.yml.example` to `application-sandbox.yml` and fill in the credentials (or set them as environment variables)
4. Boot with `SPRING_PROFILES_ACTIVE=sandbox`

See [`DEPLOYMENT.md`](./DEPLOYMENT.md) for the full sandbox-to-live cutover checklist.

---

## Project structure

```
src/main/java/com/esusu/backend/
├── EsusuApplication.java   # entry point
├── audit/                  # AOP-based audit log via @Auditable
├── auth/                   # JWT + OTP + refresh rotation
├── bill/                   # Bills Payment (§ VAS)
├── common/                 # correlation IDs, PII crypto, logging
├── contribution/           # scheduled + on-demand contributions
├── diagnostics/            # sandbox / local dev endpoints
├── group/                  # groups, memberships, roles
├── health/                 # /api/v1/health/*
├── kyc/                    # BVN, NIN, Name Enquiry
├── ledger/                 # append-only money ledger
├── loan/                   # savings-backed micro-loans + trust-score gating
├── monnify/                # 7 Monnify HTTP clients + local no-op stubs
├── notification/           # in-app, push, SMS, email fanout
├── observability/          # Micrometer counters
├── payout/                 # single/bulk/paycode disbursements
├── reconciliation/         # nightly ledger-vs-Monnify comparison
├── security/               # filters, rate limits, transaction PINs
├── trustscore/             # score events feeding loan eligibility
├── user/                   # accounts, reserved accounts, bank accounts
├── wallet/                 # per-user / per-group Monnify wallets
└── webhook/                # HMAC verification, idempotency, DLQ
```

18 Flyway migrations under `src/main/resources/db/migration/`.

---

## Further reading

- [`DEPLOYMENT.md`](./DEPLOYMENT.md) — production deployment runbook, sandbox-to-live cutover, zero-downtime deploy, rollback procedures
- [`MONITORING.md`](./MONITORING.md) — metrics catalog, structured logging shape, PII redaction
- Handoff docs (`HANDOFF-*.md`) — phase-by-phase build history and design decisions
- Swagger UI at `/swagger-ui.html` when the app is running — full interactive OpenAPI spec

---

## Sandbox notes

Esusu is built and tested against Monnify's sandbox environment. Sandbox-to-live migration is a documented one-config profile flip (Spring profile change + credentials swap) — see `DEPLOYMENT.md` for the cutover checklist. Per Monnify's Hackathon Cheat Sheet Pro-Tip #3, sandbox disbursements default to OTP; contact Monnify's integration team to disable OTP for a seamless demo.

---

## Team

Built for the Monnify API Conf Hackathon 2026.

Frontend: [github.com/Enoch-Oghene/esusu-frontend](https://github.com/Enoch-Oghene/esusu-frontend)

---

## License

Proprietary — all rights reserved. Contact the team for licensing inquiries.
