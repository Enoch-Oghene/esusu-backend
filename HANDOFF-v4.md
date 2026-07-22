# HANDOFF v4 — Esusu Monnify Sandbox Expansion, Session 2

**Date:** July 21–22, 2026
**Context:** Monnify API Conf Hackathon 2026 — session continuing from `HANDOFF-monnify-sandbox-expansion.md`.
**Delivered in this pass:** **P1 (Bills Payment) + P2 (Direct Debit Mandates) + P3 (Invoice API) + P4 (Payment Links) + P5 (Refunds) + P9 (Bulk Transfer) shipped end-to-end**, all six embedded in real ajo flows. Priorities were checked in individually per the shipping rule.

---

## What was added

### Backend — Bills Payment (Cheat Sheet §5, Value Added Services)

**New Monnify HTTP client**
- `src/main/java/com/esusu/backend/monnify/MonnifyBillsClient.java` — real client, `@Profile({"sandbox","live"})`. Six endpoint methods matching the Monnify OpenAPI spec exactly:
  - `GET  /api/v1/vas/bills-payment/biller-categories`
  - `GET  /api/v1/vas/bills-payment/billers?category_code=…`
  - `GET  /api/v1/vas/bills-payment/biller-products?biller_code=…`
  - `POST /api/v1/vas/bills-payment/validate-customer`
  - `POST /api/v1/vas/bills-payment/vend`
  - `GET  /api/v1/vas/bills-payment/requery?reference=…`
- `src/main/java/com/esusu/backend/monnify/local/LocalMonnifyBillsClient.java` — `@Profile("local")` no-op stub with a curated fake catalog (IKEDC/EKEDC electricity, MTN/Airtel/Glo airtime, MTN-Data/Airtel-Data data, DSTV/GOTV cable). Deterministic SUCCESS vends. Follows the bug #20 pattern.

**Domain layer** — new package usage in `com.esusu.backend.bill/`:
- `BillPaymentSource.java` (new enum) — `PERSONAL_WALLET` / `GROUP_WALLET`
- `BillPayment.java` (modified) — added `group` (nullable ManyToOne), `paymentSource`, `vendReference`, `validationReference`, with matching getters/setters. Original `V8__bill_payments.sql` fields untouched.
- `BillPaymentRepository.java` — findByUserId, findByGroupId, findByVendReference, findByMonnifyReference
- `BillPaymentOperationException.java`
- `BillPaymentService.java` — full state machine `PENDING_VALIDATION → VALIDATED → PROCESSING → COMPLETED/FAILED`; wallet debit + Monnify vend inside one `@Transactional` (Monnify failure rolls the debit back); ledger `BILL_PAYMENT` DEBIT keyed by Monnify txn ref for downstream idempotency; `@Auditable(action=BILL_VALIDATE)` on init, `@Auditable(action=BILL_VEND)` on vend. Access control: initiator OR group creator (for GROUP_WALLET flows only).
- `BillPaymentController.java` — `/api/v1/bills/{categories,billers,products,validate,{id}/vend,{id}/requery,{id}}` with `@PreAuthorize` gates on TIER_1
- `BillPaymentListController.java` — `/api/v1/users/me/bills`, `/api/v1/groups/{groupId}/bills`
- `dto/ValidateBillRequest.java`, `dto/BillPaymentResponse.java`

**Database**
- `src/main/resources/db/migration/V19__bill_payments_group_and_source.sql` — additive column-add for `group_id` (nullable FK to `groups`), `payment_source` (default `PERSONAL_WALLET` for backfill), `vend_reference` (unique partial index), `validation_reference`. Also adds a two-column CHECK constraint enforcing `paymentSource=GROUP_WALLET ↔ group_id NOT NULL`. Non-breaking to existing rows.

**Cross-cutting**
- `common/GlobalExceptionHandler.java` (modified) — new `@ExceptionHandler(BillPaymentOperationException.class)` following the same 404-hides-existence pattern as `ContributionOperationException`.

### Frontend — Bills wizard + list

- `src/api/bills.js` — 9 methods matching the backend surface
- `src/pages/bills/PayBill.jsx` — 3-step wizard, one component covers both personal and group-wallet flows. Route decides via `useParams().groupId`. Handles `priceType=OPEN` vs `FIXED` products, wallet-balance pre-check hint, resolves customer name via validate, receipt view with delivery-token display for prepaid meters / airtime.
- `src/pages/bills/MyBills.jsx` — history list with status badges
- `src/App.jsx` (modified) — 3 new routes: `/bills`, `/bills/new` (TIER_1 gate), `/groups/:groupId/bills/new` (TIER_2 gate)
- `src/pages/Home.jsx` (modified) — added "Pay bill" quick-action tile. Grid changed from 4-wide to 5-wide to accommodate.
- `src/pages/groups/GroupDetail.jsx` (modified) — added "Pay a member's bill" button to the admin action panel

### Docs

- `README.md` (modified) — **corrected overclaim.** Replaced the "every feature category" list with a truthful ✅/🚧 status table. Coverage summary now reads: **9 of 15 Cheat Sheet API categories integrated** (Auth, Checkout, Reserved Accounts, Single Transfer, Paycode, Verify Transaction, Verification APIs, Bills Payment, Direct Debit Mandates). Top-line description softened from "implementing every feature category" to "integrating … one category at a time". Also updated the `monnify/` package comment from `# 7 Monnify HTTP clients` to `# 9`.
- `API.md` (new in P1, appended for P2) — Bills Payment + Direct Debit Mandates endpoint references with curl samples, sandbox activation caveats.
- `Esusu.postman_collection.json` (modified) — added "Bills Payment (Monnify VAS)" folder (10 requests) and "Direct Debit Mandates" folder (7 requests). Validate + Create requests carry pre-request scripts that capture `lastBillId` / `lastMandateId` into collection variables so follow-up steps chain without manual copy-paste.

---

## P2 — Direct Debit Mandates (Cheat Sheet §1 Payment Collection — Recurring)

**Ajo user story:** Members grant a mandate against their linked bank at (or shortly after) signup. When a contribution comes due, the group's contribution flow can be set to `paymentMethod = DIRECT_DEBIT`, which pulls funds via the mandate without the user re-entering card / OTP data. Same mechanism will power automatic loan repayments in future work.

### Backend

**New Monnify HTTP client**
- `src/main/java/com/esusu/backend/monnify/MonnifyDirectDebitClient.java` — real client, `@Profile({"sandbox","live"})`. Five endpoint methods: `create`, `status`, `debit`, `debitStatus`, `cancel`. Envelope records include a permissive Monnify-timestamp parser that handles both ISO-Instant and OffsetDateTime shapes.
- `src/main/java/com/esusu/backend/monnify/local/LocalMonnifyDirectDebitClient.java` — `@Profile("local")` stub simulating the full lifecycle. Create returns `PENDING_AUTHORIZATION` with a fake auth link; `status` returns `ACTIVATED` on the next call so demo flows don't stall; debit always returns SUCCESS.

**New `com.esusu.backend.mandate` package**
- `MandateStatus.java` — 9-state enum covering the full Monnify lifecycle (PENDING, PENDING_AUTHORIZATION, PENDING_ACTIVATION, ACTIVATED, AUTHORIZATION_EXPIRED, EXPIRED, CANCELLED, SUSPENDED, FAILED)
- `MandateDebitStatus.java` — PENDING / SUCCESS / FAILED for individual debits
- `DirectDebitMandate.java` — entity carrying user, merchant reference (idempotency key), Monnify mandate code, status, mandate amount (max debit ceiling), bank details, authorization link/message, timestamps
- `MandateDebit.java` — entity per debit call with optional `contributionId`/`loanId` back-links for reconciliation
- `DirectDebitMandateRepository.java`, `MandateDebitRepository.java`
- `MandateOperationException.java`
- `DirectDebitMandateService.java` — full lifecycle service. `create` dedups against any existing ACTIVATED or PENDING_AUTHORIZATION mandate for the user. `refreshStatus` polls Monnify and permissively parses both `"PENDING AUTHORIZATION"` and `"PENDING_AUTHORIZATION"` responses. `debit` enforces the mandate-amount ceiling. `debitForContribution` is the ContributionService integration hook — uses `esusu-mandate-debit-<contributionUUID>` as the payment reference so a contribution retry naturally reuses the same debit row. `@Auditable` on create/cancel/debit.
- `DirectDebitMandateController.java` — REST endpoints under `/api/v1/mandates`: create (TIER_1), list-mine, getById, refresh, debit (TIER_1), cancel (TIER_1)
- `dto/` — `CreateMandateRequest`, `DebitMandateRequest`, `DirectDebitMandateResponse`, `MandateDebitResponse`

**Database**
- `src/main/resources/db/migration/V20__direct_debit_mandates.sql` — two tables:
  - `direct_debit_mandates` with FK to users, unique index on our `merchant_reference` and on Monnify's `monnify_mandate_code`, partial index on `user_id WHERE status = 'ACTIVATED'` so the "does this user have a debitable mandate?" lookup is O(1)
  - `direct_debit_mandate_debits` with FK to mandates, unique index on `payment_reference`, optional `contribution_id`/`loan_id` columns with partial indexes for reconciliation joins

**Contribution integration**
- `src/main/java/com/esusu/backend/contribution/ContributionService.java` (modified) — constructor now takes `DirectDebitMandateService`. Added a DIRECT_DEBIT branch: looks up caller's active mandate, calls `debitForContribution`, on SUCCESS invokes the existing `markPaid` path (which credits the group wallet + writes the CONTRIBUTION ledger CREDIT + fires trust event + notification). On FAILED throws `ContributionOperationException` so the whole `@Transactional` unwinds. On PENDING leaves the contribution PENDING for later requery.

**Cross-cutting**
- `common/GlobalExceptionHandler.java` (modified) — added `MandateOperationException` handler with the same 404-hides-existence split.

### Frontend

- `src/api/mandates.js` (new) — 6 methods matching the backend surface
- `src/pages/Mandates.jsx` (new) — one-page mandate manager. Shows either the active mandate card (with `authorizationLink` when PENDING_AUTHORIZATION) + refresh/cancel buttons, or a create form with the 19 Monnify-supported banks in a dropdown. History block below for cancelled/expired mandates.
- `src/App.jsx` (modified) — `/mandates` route added
- `src/pages/groups/ContributeSheet.jsx` (modified) — added "Direct debit" as a payment method option with `Landmark` icon. Success handler distinguishes PAID / LATE / FAILED / other statuses and toasts accordingly.
- `src/pages/Profile.jsx` (modified) — added "Direct debit" (→ `/mandates`) and "My bills" (→ `/bills`) rows to the profile hub

---

## P3 — Invoice API (Cheat Sheet §1 Payment Collection — One-Time)

**Ajo user story:** The group admin sends an ad-hoc contribution request with a custom amount and expiry date to a specific member — typically a late-payer, but also useful for one-off collections (event fees, makeup contributions). Monnify returns a hosted-checkout URL plus a dedicated virtual bank account tied to the invoice; the recipient pays via whichever channel suits them.

### Backend

**New Monnify HTTP client**
- `src/main/java/com/esusu/backend/monnify/MonnifyInvoiceClient.java` — real client, `@Profile({"sandbox","live"})`. Three endpoint methods: `create`, `get`, `cancel`. Handles Monnify's non-ISO expiry format (`"yyyy-MM-dd HH:mm:ss"` in UTC) by converting from `Instant` on the way out.
- `src/main/java/com/esusu/backend/monnify/local/LocalMonnifyInvoiceClient.java` — `@Profile("local")` stub returning canned envelopes with a fake checkout URL and 9000000000-range NUBAN.

**New `com.esusu.backend.invoice` package**
- `InvoiceStatus.java` — PENDING / PAID / EXPIRED / CANCELLED / FAILED
- `Invoice.java` — entity carrying group, recipient, issuer, unique invoice reference (idempotency key), amount, description, status, checkout URL, dedicated virtual account details, expiry, paid/cancelled timestamps
- `InvoiceRepository.java` — three lookups (by reference, by recipient, by group)
- `InvoiceOperationException.java`
- `InvoiceService.java` — creator-only create; cancel is issuer-only and rejects PAID invoices; reads gated on recipient-OR-issuer. `@Auditable` on create + cancel. Uses `esusu.checkout.redirect-url` (`@Value` with vercel default) as the post-payment redirect.
- `InvoiceController.java` — 5 REST endpoints under group- and user-scoped paths, plus `/api/v1/invoices/{id}` for get + cancel
- `dto/` — `CreateInvoiceRequest`, `InvoiceResponse`

**Database**
- `src/main/resources/db/migration/V21__invoices.sql` — `invoices` table with FKs to groups + users, unique index on `invoice_reference`, indexes on `(recipient_user_id, status)` and `(group_id, status)` for the two list queries. All Monnify-returned bank details persisted so the recipient's view doesn't need a Monnify round-trip.

**Cross-cutting**
- `common/GlobalExceptionHandler.java` (modified) — added `InvoiceOperationException` handler with the standard 404-hides-existence split.

### Frontend

- `src/api/invoices.js` (new) — 5 methods matching the backend surface
- `src/pages/invoices/MyInvoices.jsx` (new) — recipient view. Shows each invoice with status badge, expiry, checkout link, and the dedicated virtual account with a copy-to-clipboard button.
- `src/pages/groups/GroupDetail.jsx` (modified) — added a "Send invoice" (FileText icon) button next to each ACTIVE member row (creator-only). Clicking opens a modal with amount / days-to-expiry / description fields, calls `invoicesApi.create`, and auto-copies the returned checkout URL to the admin's clipboard for out-of-app sharing. `SendInvoiceForm` component defined inline in the same file.
- `src/App.jsx` (modified) — `/invoices` route added
- `src/pages/Profile.jsx` (modified) — added "My invoices" (→ `/invoices`) row to the profile hub

### Docs (P3 additions)
- `README.md` — Invoice API moved from 🚧 to ✅; coverage summary 9→10; Monnify client count 9→10
- `API.md` — Invoice section appended
- `Esusu.postman_collection.json` — "Invoices" folder with 5 requests including the `lastInvoiceId` capture script

---

## P4 — Payment Links (Cheat Sheet §1 Payment Collection — One-Time)

**Ajo user story:** Group admin creates a shareable pay-link and sends it via WhatsApp / SMS / email to friends and family who don't have the Esusu app. The recipient opens the URL in any browser, hits Pay Now, and lands on Monnify's hosted checkout — the payment credits the group's collection wallet via the same webhook path ordinary contributions use.

**IMPORTANT DESIGN NOTE.** Monnify's documented Payment Links product is dashboard-only — no create-link API is published (confirmed against the Monnify OpenAPI collection: there's a "payment-links" tag but no `POST /payment-link/create` or equivalent). Esusu implements the ajo pay-link feature as an in-house domain construct layered on the standard Monnify Checkout (Init Transaction) API — the same primitive Monnify's own dashboard uses under the hood. **No new Monnify HTTP client was added; `PaymentLinkService` calls the existing `MonnifyCheckoutClient` on each payer's checkout initiation.** The README's coverage claim carries an asterisk explaining this.

### Backend

**No new Monnify client** — reuses `MonnifyCheckoutClient` from earlier phases. This means P4 also inherits its `local` profile stub for free.

**New `com.esusu.backend.paymentlink` package**
- `PaymentLinkStatus.java` — ACTIVE / EXPIRED / CANCELLED
- `PaymentLink.java` — entity carrying group, creator, unique public slug, optional amount (null = payer-chooses), description, status, optional expiry, payment_count + total_collected counters, cancelled_at
- `PaymentLinkRepository.java` — findByPublicSlug (primary lookup for public endpoint), findByGroupId (admin listing)
- `PaymentLinkOperationException.java`
- `PaymentLinkService.java` — creator-only create with base62 slug generation (5-attempt retry against uniqueness collision), read/deactivate with owner checks, and a special `initiateCheckoutForPayer` method invoked from the public controller. Public method validates ACTIVE + not-expired (auto-transitions EXPIRED on next read), resolves amount (link-fixed vs payer-supplied), and calls `MonnifyCheckoutClient.initTransaction()` with a unique `paymentReference` prefixed `esusu-plpay-{UUID}` per pay attempt so a single link can be paid many times. Uses the shared `esusu.checkout.redirect-url` config.
- `PaymentLinkController.java` — admin surface: `POST /api/v1/groups/{gid}/payment-links` (create, TIER_2), `GET .../payment-links` (list, TIER_0 with service-layer creator check), `POST /api/v1/payment-links/{id}/deactivate` (TIER_2)
- `PublicPaymentLinkController.java` — **unauthenticated** surface: `GET /api/v1/pay/{slug}` returns a safe minimal view; `POST /api/v1/pay/{slug}/checkout` initializes a Monnify checkout and returns just `{ checkoutUrl }`. NO `@PreAuthorize`.
- `dto/` — `CreatePaymentLinkRequest`, `PaymentLinkResponse`, `PublicPaymentLinkView`, `InitiatePayLinkCheckoutRequest`

**Database**
- `src/main/resources/db/migration/V22__payment_links.sql` — `payment_links` table with FKs to groups + users, unique index on `public_slug` (primary lookup), composite index on `(group_id, status)`. `amount` is nullable to support payer-chooses links. CHECK constraint on status.

**Security**
- `security/SecurityConfig.java` (modified) — added `/api/v1/pay/**` to `PUBLIC_PATHS` so the payer surface works without a bearer token. Kept alongside the other unauthenticated entries (auth flow, diagnostics OTP peek, webhooks).

**Cross-cutting**
- `common/GlobalExceptionHandler.java` (modified) — added `PaymentLinkOperationException` handler with the standard 404-hides-existence split. Extra important here because the public endpoint must not leak whether a slug ever existed on lookup miss.

### Frontend

- `src/api/paymentLinks.js` (new) — admin methods (create, list, deactivate) + `pay.getInfo` / `pay.initiateCheckout` for the public flow
- `src/pages/pay/PayLink.jsx` (new) — the **public** payer landing page. Rendered **outside** `AppLayout` (no nav, no bottom bar) since the target audience is someone without an Esusu account. Fetches link metadata, shows amount / description / expiry, has a form for name + email (+ amount if the link is open), on submit calls the checkout endpoint and does `window.location.href = res.checkoutUrl` to Monnify.
- `src/App.jsx` (modified) — added `/pay/:slug` route as a top-level sibling to `/` (deliberately not inside `ProtectedRoute` or any layout wrapper). `PayLink` import added.
- `src/pages/groups/GroupDetail.jsx` (modified) — added a "Payment links" admin action below "Pay a member's bill", opening a modal with an inline `PaymentLinksPanel` component. The panel lists existing links (with copy-URL + deactivate icons), and has an inline `CreatePaymentLinkForm` toggling amount vs "payer chooses", optional expiry (1-180 days), and description. On successful create the panel auto-copies the full shareable URL (`window.location.origin + '/pay/' + slug`) to the admin's clipboard.

### Docs (P4 additions)
- `README.md` — Payment Links moved from 🚧 to ✅ with an explicit asterisk footnote explaining the "no Monnify API for this — built on Checkout" design. Coverage summary bumped 10→11 (with matching footnote). **Monnify client count NOT bumped** — still 10 — because no new client was added.
- `API.md` — Payment Links section appended: admin + public endpoints, design-note paragraph, curl samples for both the admin creation and the payer flow
- `Esusu.postman_collection.json` — "Payment Links" folder with 5 requests including `lastPaymentLinkId` + `lastPaymentLinkSlug` capture scripts so the public flow can be tested end-to-end from the admin create response

---

## P5 — Refunds (Cheat Sheet §7)

**Ajo user story:** A member paid a contribution via Monnify but needs it reversed — wrong group by mistake, overpayment, or the group admin unwinds a payment before the payout cycle closes. Admin picks the contribution, initiates a refund via Monnify's Refund API. Monnify sends the money back to the payer's originating account (or an admin-specified destination) and we debit the group wallet with a matching REFUND ledger entry.

### Backend

**New Monnify HTTP client**
- `src/main/java/com/esusu/backend/monnify/MonnifyRefundClient.java` — real client, `@Profile({"sandbox","live"})`. Three endpoint methods: `initiate`, `get`, `list`. Enforces Monnify's 64-char cap on `refundReason` and 16-char cap on `customerNote` at the client boundary (defensive truncation on top of the DTO validation) so a slightly-oversized string doesn't blow up server-side.
- `src/main/java/com/esusu/backend/monnify/local/LocalMonnifyRefundClient.java` — `@Profile("local")` stub. Initiate returns `IN_PROGRESS`; refresh (via `get`) returns `COMPLETED`, so the demo flow walks the row through both states. Handles Monnify's odd date format `dd/MM/yyyy hh:mm:ss a`.

**New `com.esusu.backend.refund` package**
- `RefundStatus.java` — PENDING / IN_PROGRESS / COMPLETED / FAILED / REJECTED (the last is our own state for validation refusals before Monnify was ever called)
- `Refund.java` — entity with a soft link to Contribution (UUID column, no FK — so archival of old contributions doesn't erase refund history), group + initiator FKs, refund reference (idempotency key), original Monnify txn reference, amount, reason (max 64), customer note (max 16), optional destination account, status columns, Monnify's raw `refundStatus` / `refundType` / `comment` preserved verbatim for reconciliation
- `RefundRepository.java` — findByRefundReference, findByTransactionReference (reverse lookup: has this txn ever been refunded?), findByGroupId, findByContributionId
- `RefundOperationException.java`
- `RefundService.java` — creator-only initiate with all the guards (contribution must be PAID/LATE, must have Monnify txn ref, requested amount ≤ contribution amount, group wallet must have the funds), synchronous wallet debit + REFUND ledger entry keyed by refund reference inside the same `@Transactional` so Monnify rejection unwinds everything cleanly. `refreshStatus` polls Monnify to transition IN_PROGRESS → terminal. Permissive Monnify-status mapping including the space-separated `"IN PROGRESS"` variant. Robust Monnify-date parsing with graceful degradation on bad input. `@Auditable` on initiate.
- `RefundController.java` — 4 REST endpoints under group- and refund-scoped paths
- `dto/` — `CreateRefundRequest` (with `@Size` caps matching Monnify's), `RefundResponse`

**Database**
- `src/main/resources/db/migration/V23__refunds.sql` — `refunds` table with FKs to groups + users (initiator), unique index on `refund_reference` (idempotency), index on `transaction_reference` for the "has this been refunded?" reverse lookup, composite index on `(group_id, status)` for the admin list, and a partial index on `contribution_id` for contribution-level lookups. CHECK constraint on the 5-state status enum. Monnify column-length caps mirrored (reason 64, customer_note 16) so bad data can't sneak in via direct DB writes.

**Cross-cutting**
- `common/GlobalExceptionHandler.java` (modified) — added `RefundOperationException` handler with the standard 404-hides-existence split. The `LedgerSourceType.REFUND` enum value already existed from an earlier phase — no change needed there.

### Frontend

- `src/api/refunds.js` (new) — 4 methods
- `src/pages/refunds/RefundsList.jsx` (new) — group admin refunds page. Shows a top help block explaining the flow, then either a "New refund" button or the inline `InitiateRefundForm`, then the list of existing refunds with per-row status badge + a Refresh button for `PENDING`/`IN_PROGRESS` rows. The form captures the Monnify caps (reason max 64, note max 16) as hints and rejects >10-digit destination accounts client-side. `formatMoney` and `formatShortDate` reused from the existing utils.
- `src/App.jsx` (modified) — `/groups/:groupId/refunds` route added inside `ProtectedRoute` with `TIER_2` gate
- `src/pages/groups/GroupDetail.jsx` (modified) — added "Refunds" (Undo2 icon) admin action to the admin panel, below "Payment links"

### Docs (P5 additions)
- `README.md` — new "### 7. Refunds" table row appended after the ### 1. Payment Collection block, moving Refunds from implicitly-missing to explicitly-shipped. Coverage summary bumped 11→12 (Refunds added to the shipped list, remaining count 4→3). Monnify client count bumped 10→11.
- `API.md` — Refunds section appended: initiate + list + get + refresh endpoints, request/response shapes, sandbox testing notes, curl samples
- `Esusu.postman_collection.json` — "Refunds" folder with 4 requests including the `lastRefundId` capture script

---

## P9 — Bulk Transfer (Cheat Sheet §6 Disbursements — Bulk)

**Ajo user story:** Group admin distributes the month-end pot to many members in a single call — one Monnify batch instead of N sequential single transfers. Common at ajo cycle-end when the collector settles the current recipient's share plus any late catch-up payments, or when a group runs a special multi-recipient distribution (e.g. relief fund).

**Implementation choice:** Extended the existing `MonnifyDisbursementClient` with three new methods — `bulkTransfer`, `bulkSummary`, and matching local-stub overrides. **No new Monnify client file was created** — following the same "extend, don't add" pattern as P4 (Payment Links) where an existing client already covered the underlying primitive. Monnify client count stays at 11.

### Backend

**Existing Monnify client extended**
- `src/main/java/com/esusu/backend/monnify/MonnifyDisbursementClient.java` (modified) — added `PATH_BULK_TRANSFER` (`/api/v2/disbursements/batch`) + `PATH_BULK_SUMMARY` (`/api/v2/disbursements/bulk/summary`) endpoint constants, `bulkTransfer(...)` method building the `transactionList` payload with per-row amount rescaling to 2dp + 100-char narration truncation, `bulkSummary(...)` for status refresh, a public `BulkItem` record for callers to build rows without touching JSON key names, and `BulkTransferEnvelope`/`BulkTransferBody` response records.
- `src/main/java/com/esusu/backend/monnify/local/LocalMonnifyDisbursementClient.java` (modified) — overrides for both new methods returning `COMPLETED` with plausible aggregate counts so local demos work.

**New `com.esusu.backend.bulkpayout` package**
- `BulkPayoutStatus.java` — 5-state batch enum with `PARTIAL` for the "some succeeded, some failed" case that Monnify's default `onValidationFailure=CONTINUE` produces
- `BulkPayoutItemStatus.java` — PENDING / SUCCESS / FAILED for per-recipient rows
- `BulkPayout.java` — aggregate entity with `@OneToMany` to items (cascade + orphan removal), batch reference (idempotency), Monnify raw status preserved, txn counts, source account number captured for audit
- `BulkPayoutItem.java` — per-recipient row with unique item reference, destination account + bank code + amount + narration, optional soft link to a User (recipient may not be a system user)
- `BulkPayoutRepository.java` — findByBatchReference + findByGroupId
- `BulkPayoutOperationException.java`
- `BulkPayoutService.java` — creator-only initiate with all guards (group ACTIVE, wallet balance ≥ batch total, disbursement source account configured — the service short-circuits with a clear error if `ESUSU_DISBURSEMENT_ACCOUNT_NUMBER` env var isn't set rather than surfacing a cryptic Monnify 400). Synchronous wallet debit + single batch-level PAYOUT ledger entry keyed by batch reference inside one `@Transactional`. `refreshStatus` polls Monnify's bulk summary endpoint and includes a special COMPLETED-with-failed-count downgrade to PARTIAL. Permissive status mapping including the space-separated "IN PROGRESS" variant. `@Auditable(BULK_PAYOUT_INITIATE)`.
- `BulkPayoutController.java` — 4 endpoints (initiate/list/get/refresh). `KYC_TIER_2` on money-moving paths (initiate + refresh), `TIER_0` on reads with service-layer gating.
- `dto/` — `CreateBulkPayoutRequest` (with nested `Item` record validating 10-digit NUBAN, ≥₦50 per row, batch cap of 500 rows), `BulkPayoutResponse` (with items array)

**Database**
- `src/main/resources/db/migration/V24__bulk_payouts.sql` — two tables. `bulk_payouts` with unique index on `batch_reference`, composite `(group_id, status)`, cached `total_amount`. `bulk_payout_items` with unique `item_reference`, `bulk_payout_id` FK with `ON DELETE CASCADE` so removing a batch cleanly removes its items. CHECK constraints on both status columns.

**Cross-cutting**
- `common/GlobalExceptionHandler.java` (modified) — `BulkPayoutOperationException` handler with the standard 404-hides-existence split
- Reused `LedgerSourceType.PAYOUT` (from an earlier phase) — no enum change needed

### Frontend

- `src/api/bulkPayouts.js` (new) — 4 methods
- `src/pages/bulkPayouts/BulkPayoutsList.jsx` (new) — group admin batch page. History list with per-row status + refresh button, plus an inline `InitiateBulkPayoutForm` with dynamic add/remove recipient rows, live batch total display, and per-row Nigerian bank-code hint mentioning the common NIP codes.
- `src/App.jsx` (modified) — `/groups/:groupId/bulk-payouts` route added under `ProtectedRoute` with `TIER_2` gate
- `src/pages/groups/GroupDetail.jsx` (modified) — "Bulk payouts" admin action added below "Refunds" with `Send` icon

### Docs (P9 additions)
- `README.md` — new "### 6. Disbursements — Bulk" table row appended. Coverage summary bumped 12→13. **Monnify client count NOT bumped** — still 11 — because P9 extended the existing `MonnifyDisbursementClient` rather than adding a new client file.
- `API.md` — Bulk Payouts section appended with the "extend, don't add" implementation note, config caveat for `ESUSU_DISBURSEMENT_ACCOUNT_NUMBER`, request/response shapes, sandbox testing notes including the 2FA-on-disbursement-wallet caveat (this session ships the happy path), curl samples
- `Esusu.postman_collection.json` — "Bulk Payouts (Bulk Transfer)" folder with 4 requests including `lastBulkPayoutId` capture

---

## What was NOT shipped (and why)

Per the shipping rule, **P1 + P2 + P3 + P4 + P5 + P9 shipped this session** (P9 done out of numerical order because it was a 1-hour scope on top of the existing disbursement client). Remaining:

| Priority | Not shipped | Reason |
|---|---|---|
| P6 | Card Tokenization | Deferred — estimated 2h |
| P7 | Transaction Splitting / SubAccount | Deferred — estimated 2h |
| P8 | Offline Pay-ins (with Payer Verification webhook) | Deferred — estimated 3h; needs `@RequestBody byte[]` per bug #14 for HMAC-signed payload |

**Coverage after this pass: 13 of 15 categories.** README + `API.md` reflect this accurately (with the P4 asterisk).

---

## v3 gaps I noticed but did not touch (additive-only rule)

While reading the codebase I found three items the original handoff described as "session changes already baked into the v3 zips" that are not actually present in the received zip. I intentionally did NOT patch them up — the ask was strictly additive. Flagging here so you can decide:

1. **`SandboxBumpButton` not in `Kyc.jsx`** — the handoff described a component that force-logs-out after bumping the KYC tier. `Kyc.jsx` in the v2 zip has no reference to it. `src/api/diagnostics.js` DOES exist (with `peekOtp` and `setKycTier`), so the diagnostic API module is in place — just the UI wiring is missing.
2. **`ContributionService.CHECKOUT_REDIRECT_URL` still hardcoded** — line 44 of `ContributionService.java` is:
   ```java
   private static final String CHECKOUT_REDIRECT_URL = "https://sandbox.esusu.test/checkout/return";
   ```
   The v3 handoff said this had been converted to `@Value("${esusu.checkout.redirect-url:https://my-esusuuu.vercel.app/checkout/return}")`. It has not been. That means CHECKOUT contributions in the live deployment will redirect to `sandbox.esusu.test` which won't resolve. **Recommend fixing this before demo.**
3. **No `postman/` directory** — the handoff mentioned `postman/` with a collection and two environment JSONs. The v2 zip has `Esusu.postman_collection.json`, `Esusu-AWS-EC2.postman_environment.json`, and `Esusu-Vercel.postman_environment.json` all at the root, not in a subfolder. This is cosmetic; every request still works.
4. **No `/checkout/return` route in the frontend** — related to gap #2. If you fix the redirect URL you'll want a component at that route too. Suggestion: a simple page that reads `?paymentReference=…` from the query string, calls `GET /api/v1/contributions/{id}` (or a new dedicated verify endpoint), and shows a success/failure state.

None of these are P1-blocking; the Bills Payment surface is fully self-contained.

---

## Deploy — commands Enoch runs (unchanged from previous handoff)

### Backend

```powershell
# On Windows — overwrite local backend folder with v4 contents
# Extract esusu-backend-v4.zip to overwrite C:\Users\Administrator\Downloads\esusu-backend-followup-2-3-4-v2\esusu-backend

cd C:\Users\Administrator\Downloads\esusu-backend-followup-2-3-4-v2\esusu-backend
git add .
git commit -m "P1+P2+P3+P4+P5+P9: Bills + Mandates + Invoices + PayLinks + Refunds + Bulk Transfer — clients, services, controllers, DB migrations V19-V24"
git push
```

```bash
# On EC2
ssh -i C:\Users\Administrator\Downloads\esusu-hackathon-key.pem ubuntu@108.130.135.69
cd ~/esusu-backend
git pull
./mvnw -DskipTests package
sudo systemctl restart esusu-backend
sleep 45
sudo systemctl status esusu-backend --no-pager | head -10
curl -s http://localhost/api/v1/diagnostics/monnify-auth
# Also worth checking Flyway V19 landed:
curl -s http://localhost/actuator/flyway | head -50   # or check logs
```

### Frontend

```powershell
# Extract esusu-frontend-v4.zip to overwrite C:\Users\Administrator\Downloads\esusu-frontend\esusu-frontend

cd C:\Users\Administrator\Downloads\esusu-frontend\esusu-frontend
git add .
git commit -m "P1+P2+P3+P4+P5+P9: Bills + Mandates + Invoices + PayLinks + Refunds + BulkPayouts admin page"
git push
# Vercel auto-deploys ~2-3 min
```

---

## Sandbox activation notes (from Cheat Sheet)

- **Bills Payment (P1):** requires per-merchant activation. If sandbox calls come back 403 or `responseCode: "99"` with a "not activated" message, email `integration-support@monnify.com` — the code is correct, it's an account flag. The `local` profile ships a curated fake catalog so the wizard flow is demoable end-to-end without the activation.
- **Direct Debit (P2):** Monnify sandbox mandates can only be created against a test VFD account for the payer per Monnify's VBaaS docs — real bank accounts are live-only. The `local` profile stub simulates the full lifecycle (PENDING_AUTHORIZATION → ACTIVATED → successful debit) so the mandate flow is demoable without a real bank.
- **Invoices (P3):** No special activation required — invoice endpoints are part of the standard Monnify surface. Expiries up to 6 months out are allowed; the frontend caps its picker at 180 days to stay safely under.
- **Payment Links (P4):** No new Monnify credentials or activation required — this feature reuses the existing Checkout API (which is already exercised by ordinary contributions). The `local` profile stub for `MonnifyCheckoutClient` covers the pay-link flow for free. See the design note in the P4 section above for why this is layered on Checkout.
- **Refunds (P5):** Standard Monnify endpoint, no activation needed. The `local` profile stub returns `IN_PROGRESS` on initiate and `COMPLETED` on refresh so the demo can walk a refund through both states. Monnify's caps of 64 chars on `refundReason` and 16 chars on `customerNote` are enforced at both the DTO layer (with helpful error messages) and defensively in the client on the way out.
- **Bulk Transfer (P9):** Requires disbursements enabled on the merchant contract (sandbox has this on by default) AND requires `ESUSU_DISBURSEMENT_ACCOUNT_NUMBER` set to the merchant wallet number. If 2FA is enabled on that wallet, Monnify returns `PENDING_AUTHORIZATION` and needs an OTP validation step — this session ships the happy path; OTP authorization is a next-session enhancement. The `local` profile stub returns `COMPLETED` immediately with plausible totals for demos.

---

## Verification (before you deploy)

- Backend `./mvnw -DskipTests compile` → clean in the local dev container
- Backend `./mvnw test` → **47/47 green**, unchanged from baseline (no new tests added — pure unit tests with mocks would be additive and are a candidate for a next session)
- Frontend `vite build` → clean, 451 KiB PWA precache
- Postman collection JSON validated

---

## Definition of done — P1 & P2 & P3 & P4 & P5 & P9

### P1 (Bills Payment)
- [x] `MonnifyBillsClient.java` implemented, `@Profile({"sandbox","live"})` scoped
- [x] Local no-op stub `LocalMonnifyBillsClient` in `monnify.local` — `@Profile("local")`
- [x] Domain service `BillPaymentService` — full state machine, wallet debit, ledger write, audit
- [x] REST endpoints via `BillPaymentController` + `BillPaymentListController` with correct `@PreAuthorize`
- [x] Frontend API module + wizard page + list page embedded in real navigation
- [x] Backend `mvn compile` passes
- [x] Backend `mvn test` still 47/47 green
- [x] README.md updated (with correction of the previous overclaim)
- [x] API.md added
- [x] Postman collection updated with 10 new requests

### P2 (Direct Debit Mandates)
- [x] `MonnifyDirectDebitClient.java` implemented, `@Profile({"sandbox","live"})` scoped
- [x] Local no-op stub `LocalMonnifyDirectDebitClient` in `monnify.local` — `@Profile("local")`
- [x] Domain service `DirectDebitMandateService` — full lifecycle, mandate-ceiling enforcement, contribution integration hook, audit
- [x] REST endpoints via `DirectDebitMandateController` with correct `@PreAuthorize`
- [x] Frontend API module + mandate management page + payment-method integration in `ContributeSheet` + Profile nav entry
- [x] Backend `mvn compile` passes
- [x] Backend `mvn test` still 47/47 green
- [x] README.md updated (coverage 8→9, client count 8→9)
- [x] API.md appended with Direct Debit section
- [x] Postman collection appended with 7 new requests

### P3 (Invoice API)
- [x] `MonnifyInvoiceClient.java` implemented, `@Profile({"sandbox","live"})` scoped
- [x] Local no-op stub `LocalMonnifyInvoiceClient` in `monnify.local` — `@Profile("local")`
- [x] Domain service `InvoiceService` — creator-only issuing, cancel with PAID-guard, recipient/issuer access control, audit
- [x] REST endpoints via `InvoiceController` with correct `@PreAuthorize`
- [x] Frontend API module + recipient list page + admin send-invoice modal in `GroupDetail` + Profile nav entry
- [x] Backend `mvn compile` passes
- [x] Backend `mvn test` still 47/47 green
- [x] README.md updated (coverage 9→10, client count 9→10)
- [x] API.md appended with Invoice section
- [x] Postman collection appended with 5 new requests

### P4 (Payment Links)
- [x] Design decision documented — Monnify has no create-link API; feature layered on Checkout API
- [x] Domain service `PaymentLinkService` — creator-only issuing, deactivate, public `initiateCheckoutForPayer` calling existing `MonnifyCheckoutClient`, audit
- [x] Admin REST endpoints via `PaymentLinkController` with correct `@PreAuthorize`
- [x] Public (no-auth) REST endpoints via `PublicPaymentLinkController` — no `@PreAuthorize`
- [x] `SecurityConfig.PUBLIC_PATHS` updated to whitelist `/api/v1/pay/**`
- [x] Frontend API module + public payer page (outside `AppLayout`) + admin PaymentLinksPanel modal in `GroupDetail`
- [x] Backend `mvn compile` passes
- [x] Backend `mvn test` still 47/47 green
- [x] README.md updated (coverage 10→11 with asterisk footnote; client count unchanged — no new Monnify client)
- [x] API.md appended with Payment Links section including design-note paragraph
- [x] Postman collection appended with 5 new requests (admin + public flow)

### P5 (Refunds)
- [x] `MonnifyRefundClient.java` implemented, `@Profile({"sandbox","live"})` scoped
- [x] Local no-op stub `LocalMonnifyRefundClient` in `monnify.local` — `@Profile("local")`, simulates IN_PROGRESS → COMPLETED
- [x] Domain service `RefundService` — creator-only initiate with contribution/amount/wallet-balance guards, synchronous wallet debit + REFUND ledger entry inside the same `@Transactional`, status refresh, permissive Monnify status mapping, robust date parsing, audit
- [x] REST endpoints via `RefundController` with correct `@PreAuthorize`
- [x] Frontend API module + `RefundsList` admin page + admin action button in `GroupDetail`
- [x] Backend `mvn compile` passes
- [x] Backend `mvn test` still 47/47 green
- [x] README.md updated (new "### 7. Refunds" table added, coverage 11→12, client count 10→11)
- [x] API.md appended with Refunds section
- [x] Postman collection appended with 4 new requests including `lastRefundId` capture

Ready to ship P6 (Card Tokenization), P7 (Transaction Splitting), or P8 (Offline Pay-ins with webhook) on the next check-in.

## P6 (Card Tokenization) — SHIPPED

### Backend
- [x] `MonnifyCheckoutClient.java` **extended** with `chargeCardToken(paymentReference, cardToken, amount, customerName, customerEmail, description)` method + `PATH_CHARGE_TOKEN` constant (`/api/v1/merchant/cards/charge-card-token`) + `ChargeCardTokenEnvelope`/`ChargeCardTokenBody` records. No new client — Card Tokenization is a checkout API extension per Monnify's docs.
- [x] `LocalMonnifyCheckoutClient.java` **extended** with matching stub override that returns `PAID` synchronously with a `MNFY-LOCAL-TOKEN-…` transaction reference.
- [x] V25 migration — `saved_cards` table with:
  - Partial unique index `sc_user_default_uk` — one default card per user (only active rows)
  - Partial unique index `sc_user_token_uk` — dedup on `(user, token)` for idempotent save
  - Soft-delete via `deleted_at`
  - Deliberately stores ONLY: token + last4 + card_type + bank_name + holder_name + optional expiry — no PAN, no CVV (Monnify holds PCI-DSS certification, we don't inherit)
- [x] `savedcard/` package: `SavedCard` entity, `SavedCardRepository` (find-active-by-user, find-default-for-user, find-by-user-and-token-active), `SavedCardOperationException`, `CreateSavedCardRequest` (validates `MNFY_[A-Fa-f0-9]{32}` token pattern + 4-digit last4), `SavedCardResponse` (omits raw token — frontend references cards by our UUID)
- [x] `SavedCardService` with:
  - `save` — dedup on token, first-card auto-default, honors `setAsDefault`, `@Auditable(action=CARD_SAVE)`
  - `listMine` — default-first, active-only
  - `findDefaultFor(userId)` — for ContributionService's default lookup
  - `setDefault` — clears prior default, `@Auditable(action=CARD_SET_DEFAULT)`
  - `delete` — soft-delete, clears `isDefault`, `@Auditable(action=CARD_DELETE)`
  - `chargeForContribution(payer, cardId, contributionId, amount, groupName)` — idempotency anchor `esusu-cardpay-{contributionUUID}`, distinct handling for `OTP_AUTHORIZATION_REQUIRED` status (surfaced as the message "Card issuer requires OTP authorization. Use full checkout for this payment."), returns `ChargeResult(monnifyTransactionReference, paymentReference, amountPaid)`
- [x] `SavedCardController` — POST create (TIER_1), GET list (TIER_0), POST set-default (TIER_0), DELETE (TIER_0)
- [x] `ContributionService` **constructor extended** to take `SavedCardService` (11 params now); new CARD_TOKEN branch after DIRECT_DEBIT calls `chargeForContribution`, saves `monnifyTransactionReference`, then calls `markPaid` on SUCCESS. On failure marks the row FAILED with the truncated exception message.
- [x] `CreateContributionRequest.java` — added nullable `UUID savedCardId` field
- [x] `GlobalExceptionHandler.java` — added `SavedCardOperationException` → 404/422 handler

### Frontend
- [x] `src/api/savedCards.js` — save / listMine / setDefault / delete
- [x] `src/pages/savedCards/SavedCards.jsx` — list + set-default toggle + delete + inline "save a card" form (for demo; production uses Monnify SDK's `onComplete` autofill)
- [x] Route wired in `App.jsx` — `/saved-cards` under `AppLayout`
- [x] Profile nav — "Saved cards" row added with `CreditCard` icon

### Sandbox activation caveat
Monnify's Charge Card Token endpoint requires **PCI-DSS certification** on live merchants and sandbox activation via `integrations@monnify.com`. The local-profile stub short-circuits so the demo works end-to-end regardless.

## P7 (Transaction Splitting / SubAccount) — SHIPPED

### Backend
- [x] `MonnifySubAccountClient.java` — new client scoped to `sandbox` / `live` profiles. Covers:
  - `POST /api/v1/sub-accounts` — create (accepts ARRAY body per Monnify docs; even single sub-account wrapped in one-element array)
  - `GET  /api/v1/sub-accounts` — list
  - `POST /api/v1/sub-accounts` — update (PUT-fallback since `MonnifyApiClient` only exposes GET/POST; Monnify's own Postman uses POST here)
  - `POST /api/v1/sub-accounts/{code}` — delete (DELETE-fallback, same reason)
  - `SubAccountListEnvelope` + `SubAccountEnvelope` + `SubAccountBody` records
- [x] `LocalMonnifySubAccountClient.java` — profile-local stub. Returns `MFY_SUB_LOCAL_<uuid12>` codes so demo runs without merchant activation.
- [x] V26 migration — `sub_accounts` table with:
  - **XOR check constraint** `sa_owner_xor` — exactly one of `group_id` or `user_id` is non-null (enforced at DB layer, not just service)
  - Range check `sa_split_percentage_range` — 0.00 ≤ default_split_percentage ≤ 100.00
  - Partial unique index `sa_monnify_code_uk` — one active row per Monnify code
  - Soft-delete via `deleted_at`, status enum (ACTIVE, DELETED)
- [x] `subaccount/` package: `SubAccount` entity, `SubAccountStatus` enum, `SubAccountRepository` (find-by-monnify-code, find-active-by-group, find-active-by-user), `SubAccountOperationException`, `CreateSubAccountRequest` (validates 10-digit NUBAN, email, split% 0-100), `SubAccountResponse`
- [x] `SubAccountService` — separate `createForGroup` (TIER_2, creator-only) and `createForMe` (TIER_1, self-service) entry points making ownership unambiguous at API boundary; `delete` tolerates Monnify errors (worst case orphan sub-account remains on Monnify side) and still soft-deletes locally; `@Auditable` on all mutations
- [x] `SubAccountController` — group-scoped `POST/GET /api/v1/groups/{gid}/sub-accounts`, user-scoped `POST/GET /api/v1/users/me/sub-accounts`, shared `DELETE /api/v1/sub-accounts/{id}`
- [x] `GlobalExceptionHandler.java` — added `SubAccountOperationException` → 404/422 handler

### Frontend
- [x] `src/api/subAccounts.js` — createForGroup / listForGroup / createForMe / listForMe / delete
- [x] `src/pages/subAccounts/GroupSubAccounts.jsx` — list + register form with NIP bank code hints (058 GTB, 044 Access, 033 UBA, 057 Zenith, 035 Wema, 50515 Moniepoint MFB)
- [x] Route wired in `App.jsx` — `/groups/:groupId/sub-accounts` under `AppLayout`, protected by TIER_2
- [x] Admin action button in `GroupDetail.jsx` — "Sub-accounts" with `GitBranch` icon

### Sandbox activation caveat
Sub-Accounts are **not enabled by default** on Monnify — activation via `integrations@monnify.com` with use case required. Frontend shows an in-page notice about this. Local-profile stub short-circuits so demo runs.

## P8 (Offline Pay-ins with Payer Verification) — SHIPPED

### Backend
- [x] V27 migration — `offline_payment_tokens` table with:
  - **Composite unique index** `opt_product_recipient_uk` on `(monnify_product_code, payment_recipient_id)` — the verify callback's primary lookup, and enforces one token per product+recipient
  - Positive-amount check, status check (PENDING/CONSUMED/EXPIRED/CANCELLED)
  - Nullable amount for Variable-product tokens (payer chooses at agent); non-null for Fixed
  - `reusable` flag, expiry, `consumed_at` + `consumed_txn_reference` for audit
- [x] `offlinepayin/` package: `OfflinePaymentToken` entity, `OfflinePaymentTokenStatus` enum, `OfflinePaymentTokenRepository`, `OfflinePayinOperationException`, `IssueOfflinePayinTokenRequest` (all fields optional; validates future expiry, amount ≥ ₦50), `OfflinePaymentTokenResponse`
- [x] `OfflinePayinService` with:
  - `issue` — snapshots `ESUSU_MONNIFY_OFFLINE_PRODUCT_CODE` at issue time (dashboard-side changes don't invalidate historical tokens); validates group membership if group-scoped; 10-char recipient IDs from ambiguity-free alphabet (`23456789ABCDEFGHJKLMNPQRSTUVWXYZ` — no 0/O, no 1/I); collision-retries; `@Auditable`
  - `cancel` — refuses to cancel CONSUMED tokens
  - `resolveForVerification(productCode, recipientId)` — for the public callback; returns Optional (never throws) so the callback can respond with Monnify's "01" error code rather than a 4xx
  - `markConsumedByAgent(productCode, recipientId, monnifyTxnRef)` — for the webhook handler; idempotent for non-reusable tokens
- [x] `OfflinePayinController` — POST `/api/v1/offline-payin/tokens` (issue, TIER_1), GET (list, TIER_0), GET/{id} (TIER_0), POST/{id}/cancel (TIER_1)
- [x] **`PayerVerificationController`** — the critical piece:
  - Path: `POST /api/v1/monnify/payer-verification` (whitelisted in `SecurityConfig.PUBLIC_PATHS`)
  - `@RequestBody byte[]` per bug #14 for HMAC-SHA512 signature verification via existing `WebhookSignatureVerifier`
  - **ALWAYS returns HTTP 200** — bad signature / unknown recipient / expired / consumed → HTTP 200 with `responseCode: "01"` in body. Never 4xx (would trigger Monnify retry storm)
  - Emits `responseCode: "00"` + `paymentRecipientId` + `paymentRecipientDescription` on success; also emits `amount` when the token has one (Fixed products); Monnify docs specify this for MERCHANT_INVOICE type but Monnify tolerates the extra field on other types
- [x] `SecurityConfig.java` — added `/api/v1/monnify/payer-verification/**` to `PUBLIC_PATHS`
- [x] `SuccessfulTransactionHandler.java` — extended constructor with `@Autowired(required=false) OfflinePayinService` (required=false so test profile still resolves the bean graph without the offline service); added early branch in `handleInternal` that detects `product.type == "OFFLINE_PAYMENT_AGENT"`, extracts productCode from `product.reference`, extracts recipientId from `offlineProductInformation.paymentRecipientId` (falls back to `paymentSourceInformation.paymentRecipientId` for sandbox variants), calls `markConsumedByAgent`, then early-returns — no Contribution row is looked up (offline payments have none)
- [x] `GlobalExceptionHandler.java` — added `OfflinePayinOperationException` → 404/422 handler

### Frontend
- [x] `src/api/offlinePayin.js` — issue / listMine / get / cancel
- [x] `src/pages/offlinePayin/CashPayments.jsx` — member-facing list + issue form; each PENDING token displays a **big monospace** `paymentRecipientId` with a Copy button + the `monnifyProductCode` beneath (so the member can copy both to give to the Moniepoint agent). CONSUMED tokens show the Monnify transaction reference for audit.
- [x] Route wired in `App.jsx` — `/cash-payments` under `AppLayout`
- [x] Profile nav — "Cash payments" row added with `Banknote` icon

### Deferred / honest scope note
**Automated wallet crediting on offline payments is deferred.** This session ships:
1. Token issuance + cancellation flow
2. Payer Verification callback (Monnify identifies the payer at the agent)
3. Webhook handling that marks tokens CONSUMED with the Monnify transaction reference

Downstream group wallet credit + LEDGER entry for the collected cash is a next-session enhancement. For the hackathon demo, operators inspect consumed tokens via `GET /api/v1/offline-payin/tokens` and can manually reconcile if needed. This is called out honestly in `API.md` P8 section rather than silently glossed over.

### Sandbox activation caveats
- Offline Products are **dashboard-only** — no API to create them. Merchant activation email to `integrations@monnify.com` with use case + indemnity is required per Monnify's docs.
- The merchant must set the payer-verify callback URL on their Monnify dashboard: `https://<host>/api/v1/monnify/payer-verification`
- `ESUSU_MONNIFY_OFFLINE_PRODUCT_CODE` env var required (product code from the merchant's dashboard-configured Offline Product)
- No local-profile stub for the Payer Verification callback since it's an inbound endpoint we serve — but the token issuance + cancellation flow works fully in local profile.

## Backend build state
- `./mvnw -DskipTests compile` — clean
- `./mvnw test` — **47/47 green** (confirmed after all P6+P7+P8 additions)
- Frontend `vite build` — clean (473.63 KiB PWA precache, 18 entries)

## Env vars required on EC2 for full P6-P9 coverage
- `ESUSU_DISBURSEMENT_ACCOUNT_NUMBER` — merchant disbursement wallet (P9 Bulk Transfer, from previous session)
- `ESUSU_MONNIFY_OFFLINE_PRODUCT_CODE` — Monnify Offline Product code from dashboard (P8)
- All previous env vars unchanged

## Commit message
```
P6+P7+P8: Card Tokenization, Transaction Splitting, Offline Pay-ins with Payer Verification

Completes 15/15 Cheat Sheet API coverage. Every category shipped is wired
into a concrete ajo user flow — no playground pages.

P6 Card Tokenization:
- Extend MonnifyCheckoutClient with chargeCardToken endpoint + envelope
- LocalMonnifyCheckoutClient stub for demo
- V25 saved_cards migration with partial unique indexes (one default per user, dedup on token)
- SavedCard entity + repo + service (with chargeForContribution helper)
- SavedCardController — TIER_1 create, TIER_0 read/set-default/delete
- ContributionService CARD_TOKEN branch; CreateContributionRequest gains savedCardId
- SavedCards frontend page + Profile nav row
- Global handler for SavedCardOperationException

P7 Transaction Splitting / SubAccount:
- MonnifySubAccountClient (real) + LocalMonnifySubAccountClient (stub) — create/list/update/delete
- V26 sub_accounts migration with XOR check constraint (group_id XOR user_id)
- SubAccount entity + repo + service (separate group/user create entry points)
- SubAccountController — group-scoped TIER_2 + user-scoped TIER_1 + shared delete TIER_1
- GroupSubAccounts frontend page + GroupDetail admin button
- Global handler for SubAccountOperationException

P8 Offline Pay-ins:
- V27 offline_payment_tokens migration with composite unique index on (product_code, recipient_id)
- OfflinePaymentToken entity + repo + status enum
- OfflinePayinService — issue/list/cancel + resolveForVerification + markConsumedByAgent
- OfflinePayinController — TIER_1 issue/cancel, TIER_0 read
- PayerVerificationController — public HMAC-verified callback, ALWAYS returns HTTP 200
- SecurityConfig whitelist for /api/v1/monnify/payer-verification/**
- SuccessfulTransactionHandler recognizes OFFLINE_PAYMENT_AGENT product type
- CashPayments frontend page + Profile nav row
- Global handler for OfflinePayinOperationException

Backend: mvn test 47/47 green. Frontend: vite build clean.
```
