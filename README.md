# Esusu Backend

**Production-grade Java 21 / Spring Boot backend for a digital ajo / group-savings platform for the Nigerian market — integrating Monnify's Hackathon Feature Cheat Sheet APIs into real user flows, one category at a time.**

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

Esusu progressively integrates the feature categories from Monnify's official Hackathon Feature Cheat Sheet. Every shipped surface is embedded in a real ajo user flow — no playground pages.

**Status legend:** ✅ shipped & wired into a real ajo flow · 🚧 planned

### 1. Payment Collection
| API | Status | Ajo flow it powers |
|---|---|---|
| Checkout API | ✅ | Hosted payment widget for one-off contributions |
| Customer Reserved Accounts | ✅ | Permanent NUBAN per user / group for bank-transfer contributions |
| Bills Payment API | ✅ | Group pays a member's utility (electricity / airtime / data / cable) from the group wallet as a rotation benefit — or a member pays their own bill from personal wallet |
| Direct Debit Mandates | ✅ | Members grant a mandate against their linked bank at signup; monthly contributions auto-pull on the due date via `paymentMethod: DIRECT_DEBIT`. Same mechanism will drive loan repayments |
| Dynamic & Static Invoices | ✅ | Group admin sends an ad-hoc contribution request (custom amount, expiry ≤ 180 days) to a specific member; recipient pays via Monnify checkout or the invoice's dedicated virtual account |
| Payment Links | ✅ * | Shareable pay-link (WhatsApp / SMS) — anyone with the URL can pay into a group via Monnify Checkout without an Esusu account |
| Card Tokenization | ✅ | After first CHECKOUT payment, member saves the returned card token; subsequent contributions pay in one tap via `paymentMethod: CARD_TOKEN` — no re-entering card details |
| Offline Pay-ins (Moniepoint Agents) | ✅ | Cash-only members generate a payment token, walk into any Moniepoint agent — our Payer Verification callback identifies them; Monnify webhooks the completed CASH payment |

<sub>* Monnify's documented Payment Links product is dashboard-only — no create-link API is published. Esusu implements pay-links as an in-house domain feature layered on Monnify's Checkout (Init Transaction) API, which is the same primitive Monnify's own dashboard Payment Links uses. See P4 section in `HANDOFF-v4.md`.</sub>

### 7. Refunds
| API | Status | Ajo flow it powers |
|---|---|---|
| Refund API | ✅ | Group admin reverses a paid contribution — Monnify sends funds back to the payer's original account (or an admin-specified destination); group wallet is debited and a REFUND ledger entry is written |

### 6. Disbursements — Bulk
| API | Status | Ajo flow it powers |
|---|---|---|
| Bulk Transfer | ✅ | Group admin distributes the group pot to many recipients in a single call — one Monnify batch instead of N single transfers; item-level failures don't strand the successful ones (Monnify's `onValidationFailure: CONTINUE`) |

### 2. Payouts & Disbursements
| API | Status | Ajo flow it powers |
|---|---|---|
| Single Transfers | ✅ | Individual rotating payouts to banked recipients |
| Paycode API | ✅ | 10-digit cash pickup codes for unbanked recipients |
| Bulk Transfers | ✅ | See §6 above — same primitive, cross-referenced by the Cheat Sheet |

### 3. Advanced Settlement Tools
| API | Status | Ajo flow it powers |
|---|---|---|
| Refunds API | ✅ | See §7 — same feature, cross-referenced by the Cheat Sheet |
| Transaction Splitting / SubAccount | ✅ | Group creator registers destination sub-accounts (bank account + optional default split %); future group payments can carry an `incomeSplitConfig` to route portions automatically. Members can also register personal sub-accounts as payout targets. Sub-account activation on the merchant is a one-email Monnify support request per the docs |

### 4. Identity & Verification
| API | Status | Ajo flow it powers |
|---|---|---|
| Verification APIs (KYC Match) | ✅ | BVN / NIN / Name Enquiry powering the KYC tier gating |

### 5. Value Added Services
_See Bills Payment above (§1)._

### Supporting surface (always on)
- **Auth API** — Bearer-token acquisition, Redis-cached with 401 refresh-and-retry
- **Verify Transaction** — post-payment status checks, also used by the sandbox reconciliation smoke test
- **Get Banks** — cached bank list, every bank code validated before disbursement

### Coverage summary
**15 of 15 Cheat Sheet API categories integrated** — Auth, Checkout, Reserved Accounts, Single Transfer, Paycode, Verify Transaction, Verification APIs, Bills Payment, Direct Debit Mandates, Invoice API, Payment Links*, Refunds, Bulk Transfer, **Card Tokenization**, **Transaction Splitting / SubAccount**, and **Offline Pay-ins with Payer Verification**. Every one is wired into a concrete ajo user flow; nothing is a playground page.

<sub>* Payment Links has no create-link API from Monnify — implemented as a domain feature on top of the Checkout API. See P4 section of `HANDOFF-v4.md` for the design rationale.</sub>

<sub>Sub-Accounts, Card Tokenization, and Offline Pay-ins each require merchant-side activation from Monnify (email `integrations@monnify.com`). All three ship with local-profile stubs so the demo flow runs end-to-end without waiting on activation.</sub>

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
├── monnify/                # 11 Monnify HTTP clients + local no-op stubs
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
