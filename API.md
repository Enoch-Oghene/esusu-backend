# Esusu REST API — Bills Payment (P1)

This file documents the Bills Payment REST surface added in v4. Every previously-shipped endpoint has inline javadoc on its controller — this doc will be expanded as more Cheat Sheet categories ship.

All endpoints require Bearer authentication unless otherwise noted:

```
Authorization: Bearer <access_token>
```

Base URL:
- Sandbox (EC2): `http://108.130.135.69`
- Frontend proxy (same-origin via Vercel): `/api/*`

---

## Bills Payment

Monnify Cheat Sheet §5 (Value Added Services). Embedded in two ajo user flows:

1. **Personal wallet** — a member pays their own utility bill from their own wallet. Requires `KYC_TIER_1`.
2. **Group wallet** — the group admin (creator) pays a member's utility as a rotation benefit, funded by the group's wallet. Requires `KYC_TIER_2`.

Wizard flow: `categories → billers → products → validate → vend`. The server persists a `bill_payments` row from `validate` onward so the two-step handoff between "validate customer" and "actually charge" is stateful and idempotent.

### `GET /api/v1/bills/categories`
Returns the Monnify biller categories (ELECTRICITY, DATA, AIRTIME, CABLE_TV, …). Response is Monnify's own envelope shape passed through — `responseBody.content` is the array of `{ code, name }`.

Auth: `KYC_TIER_0` (any authenticated user).

### `GET /api/v1/bills/billers?categoryCode=<code>`
Returns billers within a category (e.g. IKEDC, MTN, DSTV). `categoryCode` is optional; omit for the full list.

Auth: `KYC_TIER_0`.

### `GET /api/v1/bills/products?billerCode=<code>`
Returns products offered by a biller. Required query parameter. Each product has a `priceType` — either `OPEN` (customer chooses amount, e.g. airtime) or `FIXED` (biller-set price, e.g. a 2GB / 30-day data bundle).

Auth: `KYC_TIER_0`.

### `POST /api/v1/bills/validate`
Creates a `BillPayment` row and calls Monnify's `validate-customer`. Returns the row in `VALIDATED` state, or 422 with the biller's rejection reason.

Request body:
```json
{
  "billerType": "ELECTRICITY",
  "billerCode": "IKEDC",
  "productCode": "IKEDC-PREPAID",
  "customerReference": "04122023031",
  "amount": 5000,
  "paymentSource": "PERSONAL_WALLET",
  "groupId": null
}
```

- `billerType`: `ELECTRICITY | AIRTIME | DATA | CABLE`
- `paymentSource`: `PERSONAL_WALLET | GROUP_WALLET`
- `groupId`: required if and only if `paymentSource == GROUP_WALLET` (DB CHECK constraint enforces this). For `GROUP_WALLET`, the caller must be the group creator.

Response `201`:
```json
{
  "id": "9a...uuid",
  "userId": "...",
  "groupId": null,
  "paymentSource": "PERSONAL_WALLET",
  "billerType": "ELECTRICITY",
  "billerCode": "IKEDC",
  "productCode": "IKEDC-PREPAID",
  "customerReference": "04122023031",
  "customerName": "Local Stub Meter-Holder",
  "amount": 5000,
  "status": "VALIDATED",
  "monnifyReference": null,
  "vendReference": null,
  "deliveryToken": null,
  "validatedAt": "2026-07-21T…Z",
  "completedAt": null,
  "failureReason": null,
  "createdAt": "2026-07-21T…Z"
}
```

Auth: `KYC_TIER_1` (personal). `KYC_TIER_2` gate is applied by the frontend route + backend service for `GROUP_WALLET` flows.

### `POST /api/v1/bills/{billId}/vend`
Confirms payment. Debits the funding wallet (personal or group) atomically with the Monnify vend call — on failure the debit rolls back. On success, writes a `BILL_PAYMENT` ledger DEBIT row keyed by the Monnify transaction reference for downstream idempotency.

Response `200`:
Same `BillPaymentResponse` shape, now with `status: "COMPLETED"`, `monnifyReference`, `vendReference`, `completedAt`, and (for prepaid meters / airtime) `deliveryToken` populated.

Idempotent: a second vend on an already-`COMPLETED` bill returns the existing row.

Auth: `KYC_TIER_1`.

### `POST /api/v1/bills/{billId}/requery`
For the rare `IN_PROGRESS` case — polls Monnify's `requery` endpoint. Does not re-charge. Transitions `PROCESSING → COMPLETED` (or `FAILED`) if Monnify's status has landed.

Auth: `KYC_TIER_1`.

### `GET /api/v1/bills/{billId}`
Fetch one bill. Access-controlled: initiator OR group creator (if group-wallet) only.

Auth: `KYC_TIER_0`.

### `GET /api/v1/users/me/bills?page=&size=`
Caller's bill payment history, newest-first.

Auth: `KYC_TIER_0`.

### `GET /api/v1/groups/{groupId}/bills?page=&size=`
Bills funded by a group's wallet. Only the group creator can list.

Auth: `KYC_TIER_0`.

---

## Sandbox testing notes

- **Activation:** Monnify's Bills Payment endpoints require per-merchant activation. If the sandbox returns HTTP 403 or `responseCode: "99"` with a "not activated" message, email `integration-support@monnify.com` to enable it. The code itself is correct.
- **Local profile:** the `LocalMonnifyBillsClient` stub ships a curated catalog (IKEDC / EKEDC / MTN / AIRTEL / GLO / DSTV / GOTV plus data-bundle billers) so the wizard runs end-to-end without hitting Monnify. Vends complete deterministically as SUCCESS.
- **Sample flow (curl):**
  ```bash
  # 1. list categories
  curl -H "Authorization: Bearer $TOKEN" http://localhost/api/v1/bills/categories

  # 2. list electricity billers
  curl -H "Authorization: Bearer $TOKEN" "http://localhost/api/v1/bills/billers?categoryCode=ELECTRICITY"

  # 3. list products for IKEDC
  curl -H "Authorization: Bearer $TOKEN" "http://localhost/api/v1/bills/products?billerCode=IKEDC"

  # 4. validate a customer
  curl -X POST -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
    -d '{"billerType":"ELECTRICITY","billerCode":"IKEDC","productCode":"IKEDC-PREPAID",
         "customerReference":"04122023031","amount":5000,"paymentSource":"PERSONAL_WALLET"}' \
    http://localhost/api/v1/bills/validate

  # 5. vend (use billId from validate response)
  curl -X POST -H "Authorization: Bearer $TOKEN" \
    http://localhost/api/v1/bills/<billId>/vend
  ```

---

## Direct Debit Mandates

Monnify Cheat Sheet §1 (Payment Collection — Recurring). Ajo flow: members grant a mandate against their linked bank at (or shortly after) signup, then group contributions can auto-pull on the due date via `paymentMethod: DIRECT_DEBIT`.

Lifecycle: `PENDING → PENDING_AUTHORIZATION → PENDING_ACTIVATION → ACTIVATED → (debits) → CANCELLED/EXPIRED`.

### `POST /api/v1/mandates`
Creates a mandate for the caller. Idempotent per caller — if the user already has an `ACTIVATED` or `PENDING_AUTHORIZATION` mandate, returns that row instead of creating a duplicate. Auth: `KYC_TIER_1`.

Request:
```json
{
  "payerAccountNumber": "0123456789",
  "payerAccountBankCode": "058",
  "mandateAmount": 50000,
  "description": "Monthly Esusu contribution"
}
```

Response `201`:
```json
{
  "id": "9a...uuid",
  "userId": "...",
  "merchantReference": "esusu-mandate-…",
  "monnifyMandateCode": "MTDD|…",
  "status": "PENDING_AUTHORIZATION",
  "mandateAmount": 50000,
  "description": "Monthly Esusu contribution",
  "payerAccountNumber": "0123456789",
  "payerAccountBankCode": "058",
  "payerAccountName": "JOHN DOE",
  "authorizationLink": "https://mandate-verification.teamapt.com/?sessionId=…",
  "authorizationMessage": "Please use activation link to authenticate the mandate.",
  "startDate": "2026-07-21T…Z",
  "endDate": "2027-07-21T…Z",
  "activatedAt": null,
  "cancelledAt": null,
  "failureReason": null,
  "createdAt": "2026-07-21T…Z"
}
```

Frontend renders the `authorizationLink` for the user to click — the customer authorizes with their bank out-of-band.

### `GET /api/v1/mandates` (paged)
Caller's mandates, newest-first. Auth: `KYC_TIER_0`.

### `GET /api/v1/mandates/{id}`
One mandate by id. 404 for anyone but the owner. Auth: `KYC_TIER_0`.

### `POST /api/v1/mandates/{id}/refresh`
Polls Monnify for the current mandate status and updates the local row. Used after the user clicks the auth link to check whether it's now `ACTIVATED`. Auth: `KYC_TIER_0`.

### `POST /api/v1/mandates/{id}/debit`
Debits an `ACTIVATED` mandate. Persists a `direct_debit_mandate_debits` row keyed by our merchant `paymentReference` — retries return the original row. Auth: `KYC_TIER_1`.

Request:
```json
{ "amount": 5000, "narration": "July contribution" }
```

### `POST /api/v1/mandates/{id}/cancel`
Cancels the mandate at Monnify and locally. Irreversible. Auth: `KYC_TIER_1`.

### Contribution integration
`POST /api/v1/groups/{gid}/contributions` with `paymentMethod: "DIRECT_DEBIT"` now looks up the caller's `ACTIVATED` mandate, calls `debitForContribution`, and on a `SUCCESS` debit immediately transitions the contribution to `PAID` (which credits the group wallet + writes a `CONTRIBUTION` ledger CREDIT via the existing `markPaid` path). If the caller has no active mandate, the contribution is rejected with a 422 telling them to authorize one first.

### Sandbox testing notes
- Real Monnify sandbox mandates can only be created against a test VFD account for the payer per Monnify's VBaaS docs. In `local` profile, `LocalMonnifyDirectDebitClient` short-circuits this: `create` returns `PENDING_AUTHORIZATION` with a fake auth link, and `refreshStatus` returns `ACTIVATED` on the next call — so the demo flow runs end-to-end without a real bank.
- Sample flow (curl):
  ```bash
  # 1. create
  curl -X POST -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
    -d '{"payerAccountNumber":"0123456789","payerAccountBankCode":"058",
         "mandateAmount":50000,"description":"Monthly ajo"}' \
    http://localhost/api/v1/mandates

  # 2. refresh (simulates user completing auth)
  curl -X POST -H "Authorization: Bearer $TOKEN" \
    http://localhost/api/v1/mandates/<mandateId>/refresh

  # 3. manual debit (or let contribution service handle it via paymentMethod=DIRECT_DEBIT)
  curl -X POST -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
    -d '{"amount":5000,"narration":"Test debit"}' \
    http://localhost/api/v1/mandates/<mandateId>/debit

  # 4. cancel
  curl -X POST -H "Authorization: Bearer $TOKEN" \
    http://localhost/api/v1/mandates/<mandateId>/cancel
  ```

---

## Invoices

Monnify Cheat Sheet §1 (Payment Collection — One-Time). Ajo flow: the group admin (creator) sends an ad-hoc contribution request to a specific member with a custom amount and expiry date; the recipient pays via a Monnify-hosted checkout URL or a dedicated virtual bank account Monnify provisions with the invoice.

Only the group creator can issue an invoice. Recipients (or the issuer) can view. Only the issuer can cancel — a PAID invoice can't be cancelled.

### `POST /api/v1/groups/{groupId}/invoices`
Creates an invoice for a specific member. Auth: `KYC_TIER_2` (same gate as payouts — money is being pulled from a member's bank to the group's collection wallet).

Request:
```json
{
  "recipientUserId": "9a...uuid",
  "amount": 5000,
  "expiryDate": "2026-08-21T23:59:59Z",
  "description": "August contribution — makeup for missed July"
}
```

Response `201`:
```json
{
  "id": "…uuid",
  "groupId": "…uuid",
  "recipientUserId": "…uuid",
  "issuedByUserId": "…uuid",
  "invoiceReference": "esusu-invoice-…",
  "amount": 5000,
  "description": "August contribution — makeup for missed July",
  "status": "PENDING",
  "checkoutUrl": "https://sandbox.sdk.monnify.com/checkout/MNFY|…",
  "bankAccountNumber": "1458456122",
  "bankAccountName": "esusu-invoice-…",
  "bankName": "Providus Bank",
  "bankCode": "101",
  "expiryDate": "2026-08-21T23:59:59Z",
  "paidAt": null,
  "cancelledAt": null,
  "failureReason": null,
  "createdAt": "2026-07-22T…Z"
}
```

The frontend shows the `checkoutUrl` to the recipient as the primary payment path, and the bank account details as a secondary option.

### `GET /api/v1/groups/{groupId}/invoices` (paged)
All invoices in a group. Creator-only. Auth: `KYC_TIER_0` (but service-layer creator check).

### `GET /api/v1/users/me/invoices` (paged)
Invoices sent to the caller. Auth: `KYC_TIER_0`.

### `GET /api/v1/invoices/{id}`
One invoice. Access-controlled: recipient or issuer. Auth: `KYC_TIER_0`.

### `POST /api/v1/invoices/{id}/cancel`
Issuer-only. Cannot cancel a `PAID` invoice. Auth: `KYC_TIER_2`.

### Sandbox testing notes
- Monnify expects `expiryDate` in `"yyyy-MM-dd HH:mm:ss"` format (space-separated, UTC) — the backend converts our ISO `Instant` to that on the way out.
- Sandbox Monnify accepts up to 6 months in the future; the frontend caps its picker at 180 days to stay under that.
- The `local` profile stub returns a canned envelope with a fake checkout URL and a fake 9000000000-range NUBAN. Cancel deterministically returns CANCELLED. Get always returns PENDING (real webhooks / diagnostics are how invoices transition to PAID in this app).

---

## Payment Links

Cheat Sheet §1 (One-Time). Ajo flow: group admin creates a shareable pay-link (WhatsApp / SMS / email) — anyone with the URL can pay into the group via Monnify Checkout without needing an Esusu account.

**Design note.** Monnify's documented Payment Links product is dashboard-only — no create-link API is published. Esusu implements pay-links as an in-house domain construct layered on the standard Monnify Checkout (Init Transaction) API, which is the same primitive Monnify's own dashboard Payment Links uses under the hood. No new Monnify HTTP client was added for this feature; `PaymentLinkService` calls the existing `MonnifyCheckoutClient` on each payer's checkout initiation.

### Admin endpoints (authenticated)

#### `POST /api/v1/groups/{groupId}/payment-links`
Creator-only. Auth: `KYC_TIER_2`.

Request:
```json
{
  "amount": 5000,
  "description": "Family lunch collection",
  "expiryDate": "2026-08-31T23:59:59Z"
}
```
- `amount` is optional — omit for a payer-chooses link.
- `expiryDate` is optional — omit for a link that never expires.

Response `201`:
```json
{
  "id": "…uuid",
  "groupId": "…uuid",
  "createdByUserId": "…uuid",
  "publicSlug": "esusu-pl-8Ry7zK4m",
  "amount": 5000,
  "description": "Family lunch collection",
  "status": "ACTIVE",
  "expiryDate": "2026-08-31T23:59:59Z",
  "paymentCount": 0,
  "totalCollected": 0,
  "cancelledAt": null,
  "createdAt": "2026-07-22T…Z"
}
```

The `publicSlug` is what the admin embeds in shareable URLs: `https://my-esusuuu.vercel.app/pay/esusu-pl-8Ry7zK4m`.

#### `GET /api/v1/groups/{groupId}/payment-links`
Creator-only listing. Auth: `KYC_TIER_0` (with service-layer creator check).

#### `POST /api/v1/payment-links/{id}/deactivate`
Creator-only. Sets status to `CANCELLED`; the public endpoint will 422 for any subsequent payer. Auth: `KYC_TIER_2`.

### Public payer endpoints (NO auth — whitelisted in `SecurityConfig`)

#### `GET /api/v1/pay/{slug}`
Metadata for the payer landing page. Returns a minimal safe view — no owner user id, no internal UUIDs.

```json
{
  "publicSlug": "esusu-pl-8Ry7zK4m",
  "groupName": "Ikeja family lunch fund",
  "amount": 5000,
  "description": "Family lunch collection",
  "expiryDate": "2026-08-31T23:59:59Z",
  "active": true
}
```

`active` is `false` when the link is cancelled or past expiry; the frontend renders a "link no longer active" state in that case.

#### `POST /api/v1/pay/{slug}/checkout`
Payer initiates payment. Request:
```json
{
  "customerName": "Chidi Okonkwo",
  "customerEmail": "chidi@example.com",
  "amount": 5000
}
```
- `amount` is required only when the link doesn't have a fixed amount.

Response:
```json
{ "checkoutUrl": "https://sandbox.sdk.monnify.com/checkout/MNFY|…" }
```

Frontend does `window.location.href = res.checkoutUrl` to redirect the payer to Monnify.

Every pay attempt gets a unique server-side `paymentReference` (`esusu-plpay-{UUID}`), so a single link can be paid many times — each payment is independently traceable.

### Sandbox testing notes
- No new Monnify credentials are needed — Payment Links reuses the same Checkout API that ordinary contributions use.
- The `local` profile requires no changes — `LocalMonnifyCheckoutClient` (from earlier phases) already returns canned `checkoutUrl` values for the underlying Init Transaction calls.
- Sample flow (curl, admin creates + payer pays):
  ```bash
  # 1. admin: create link
  curl -X POST -H "Authorization: Bearer $ADMIN_TOKEN" -H "Content-Type: application/json" \
    -d '{"amount":5000,"description":"Test pay-link"}' \
    http://localhost/api/v1/groups/<groupId>/payment-links

  # 2. payer (no auth): fetch metadata
  curl http://localhost/api/v1/pay/esusu-pl-8Ry7zK4m

  # 3. payer (no auth): initiate checkout
  curl -X POST -H "Content-Type: application/json" \
    -d '{"customerName":"John Doe","customerEmail":"john@example.com","amount":5000}' \
    http://localhost/api/v1/pay/esusu-pl-8Ry7zK4m/checkout
  ```

---

## Refunds

Cheat Sheet §7 (Refunds). Ajo flow: group admin reverses a paid contribution — Monnify sends funds back to the payer's originating account (or an admin-specified destination), and we debit the group wallet with a matching REFUND ledger entry.

Only the group creator can initiate. The refunded contribution must:
- Have status `PAID` or `LATE`
- Have a Monnify transaction reference (i.e. was collected via Monnify — Checkout / Reserved Account / Direct Debit)
- Not exceed the current group wallet balance

Partial refunds are supported — omit `amount` to refund the full contribution amount.

### `POST /api/v1/groups/{groupId}/refunds`
Initiates a refund. Auth: `KYC_TIER_2`. Idempotent per refund reference (our internal `esusu-refund-{UUID}`).

Request:
```json
{
  "contributionId": "9a...uuid",
  "amount": 2500,
  "reason": "Duplicate payment",
  "customerNote": "Sorry!",
  "destinationAccountNumber": "0123456789",
  "destinationAccountBankCode": "058"
}
```
- `amount`, `reason`, `customerNote`, `destinationAccountNumber`, `destinationAccountBankCode` are all optional.
- Monnify hard-caps `reason` at 64 chars and `customerNote` at 16 — enforced at DTO level.
- If destination fields are omitted, Monnify refunds to the payer's originating method.

Response `201`:
```json
{
  "id": "…uuid",
  "contributionId": "…uuid",
  "groupId": "…uuid",
  "initiatedByUserId": "…uuid",
  "refundReference": "esusu-refund-…",
  "transactionReference": "MNFY|20260722|…",
  "amount": 2500,
  "reason": "Duplicate payment",
  "customerNote": "Sorry!",
  "destinationAccountNumber": "0123456789",
  "destinationAccountBankCode": "058",
  "status": "IN_PROGRESS",
  "monnifyRefundStatus": "IN_PROGRESS",
  "monnifyRefundType": "PARTIAL_REFUND",
  "monnifyComment": "Refund submitted for processing",
  "completedAt": null,
  "failureReason": null,
  "createdAt": "2026-07-22T…Z"
}
```

The group wallet is debited synchronously on this call. If Monnify accepts and returns `IN_PROGRESS` / `COMPLETED`, the debit + REFUND ledger entry stick. If Monnify rejects, everything unwinds inside the same `@Transactional`.

### `GET /api/v1/groups/{groupId}/refunds` (paged)
Group's refund history. Creator-only. Auth: `KYC_TIER_0` (with service-layer creator check).

### `GET /api/v1/refunds/{refundId}`
One refund by id. Access: creator OR initiator. Auth: `KYC_TIER_0`.

### `POST /api/v1/refunds/{refundId}/refresh`
Polls Monnify for the latest refund status and updates the local row. Used to transition `IN_PROGRESS` refunds to their terminal state (`COMPLETED` / `FAILED`). Auth: `KYC_TIER_2`.

### Sandbox testing notes
- No merchant activation needed — Refund API is standard.
- The `local` profile stub returns `IN_PROGRESS` on initiate and `COMPLETED` on refresh, so a demo can walk the row through both states.
- Monnify caveat: `refundReason` gets silently truncated to 64 chars and `customerNote` to 16 — the DTO validation catches this before serialization to avoid surprising truncation server-side.
- Sample flow (curl):
  ```bash
  # 1. initiate refund
  curl -X POST -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
    -d '{"contributionId":"<uuid>","reason":"Duplicate","customerNote":"Sorry"}' \
    http://localhost/api/v1/groups/<groupId>/refunds

  # 2. refresh status
  curl -X POST -H "Authorization: Bearer $TOKEN" \
    http://localhost/api/v1/refunds/<refundId>/refresh
  ```

---

## Bulk Payouts (Bulk Transfer)

Cheat Sheet §6 (Disbursements — Bulk). Ajo flow: group admin distributes the pot to many recipients in a single call — one Monnify batch instead of N sequential single transfers.

**Implementation note.** No new Monnify HTTP client added — three new methods (`bulkTransfer`, `bulkSummary`, and matching local stub overrides) were bolted onto the existing `MonnifyDisbursementClient`. This mirrors the P4 (Payment Links) pattern where extending an existing client is cleaner than creating a new package for a small surface.

**Config required for real Monnify.** Set `ESUSU_DISBURSEMENT_ACCOUNT_NUMBER` to the merchant wallet number on the Monnify dashboard. The service short-circuits with a clear error if this is missing (rather than surfacing a cryptic Monnify 400).

### `POST /api/v1/groups/{groupId}/bulk-payouts`
Creator-only. Auth: `KYC_TIER_2`. Batch total is debited from the group wallet synchronously on Monnify acceptance; ledger PAYOUT entry keyed by the batch reference.

Request:
```json
{
  "title": "July 2026 distribution",
  "narration": "Monthly ajo payout",
  "items": [
    {
      "amount": 15000,
      "destinationAccountNumber": "0123456789",
      "destinationBankCode": "058",
      "narration": "For Ada",
      "recipientUserId": "9a...uuid"
    },
    {
      "amount": 15000,
      "destinationAccountNumber": "0111946768",
      "destinationBankCode": "058",
      "narration": "For Tunde"
    }
  ]
}
```
- `title` required (≤100 chars).
- `narration` optional at batch level; per-item narration overrides.
- `items` up to ~500 rows (Monnify's practical cap).
- `recipientUserId` is optional bookkeeping — it doesn't affect what Monnify wires (that's driven purely by the destination account + bank code).

Response `201`:
```json
{
  "id": "…uuid",
  "groupId": "…uuid",
  "initiatedByUserId": "…uuid",
  "batchReference": "esusu-bulk-…",
  "title": "July 2026 distribution",
  "narration": "Monthly ajo payout",
  "totalAmount": 30000,
  "status": "COMPLETED",
  "monnifyBatchStatus": "COMPLETED",
  "totalTxns": 2,
  "successfulTxns": 2,
  "failedTxns": 0,
  "completedAt": null,
  "failureReason": null,
  "createdAt": "2026-07-22T…Z",
  "items": [
    {
      "id": "…uuid",
      "recipientUserId": "9a…uuid",
      "itemReference": "esusu-bulkitem-…",
      "amount": 15000,
      "narration": "For Ada",
      "destinationAccountNumber": "0123456789",
      "destinationBankCode": "058",
      "status": "PENDING",
      "failureReason": null
    },
    { … }
  ]
}
```

### `GET /api/v1/groups/{groupId}/bulk-payouts` (paged)
Creator-only listing. Auth: `KYC_TIER_0` (with service-layer creator check).

### `GET /api/v1/bulk-payouts/{id}`
One batch by id, with all its items. Access: creator OR initiator. Auth: `KYC_TIER_0`.

### `POST /api/v1/bulk-payouts/{id}/refresh`
Polls Monnify's batch summary endpoint and updates the local batch status. Also transitions COMPLETED → PARTIAL when successful/failed counts indicate partial success. Auth: `KYC_TIER_2`.

### Status semantics
Batch statuses:
- `PENDING` — local state before Monnify responded
- `IN_PROGRESS` — Monnify accepted, still processing
- `COMPLETED` — every item succeeded
- `PARTIAL` — some items succeeded, some failed (only possible under `onValidationFailure=CONTINUE`, which is the default we send)
- `FAILED` — batch rejected outright

### Sandbox testing notes
- Requires disbursements enabled on the merchant contract (Monnify's dashboard toggle). Sandbox has this on by default.
- The `local` profile stub returns `COMPLETED` immediately with plausible totals so the demo works end-to-end without real Monnify.
- Monnify caveat: if the merchant has 2FA on their disbursement wallet, the response comes back `PENDING_AUTHORIZATION` and requires an OTP authorization step (`/api/v2/disbursements/batch/validate-otp`). This session ships the happy path (no 2FA); OTP authorization is a next-session enhancement.
- Sample flow (curl):
  ```bash
  # 1. initiate batch
  curl -X POST -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
    -d '{"title":"Test batch","items":[{"amount":5000,"destinationAccountNumber":"0111946768","destinationBankCode":"058"}]}' \
    http://localhost/api/v1/groups/<groupId>/bulk-payouts

  # 2. refresh status
  curl -X POST -H "Authorization: Bearer $TOKEN" \
    http://localhost/api/v1/bulk-payouts/<batchId>/refresh
  ```

---

## P6 — Card Tokenization (Cheat Sheet §1 Recurring)

Members save the reusable card token Monnify returns after a first CHECKOUT contribution, then pay subsequent contributions in one tap.

### `POST /api/v1/saved-cards`
Save a card token after a successful checkout. The frontend intercepts Monnify's SDK `onComplete` callback and forwards `cardDetails` here. Body:
```json
{
  "monnifyCardToken": "MNFY_6A9DAD234B3E4E3C965B8F1D7BA8E0DE",
  "last4": "2293",
  "cardType": "MasterCard",
  "bankName": "Access Bank",
  "holderName": "Damilare Ogunnaike",
  "expMonth": "08",
  "expYear": "27",
  "sourceTransactionReference": "MNFY|54|20210429142557|000206",
  "setAsDefault": true
}
```
Auth: `KYC_TIER_1`. Dedup: saving the same token twice returns the existing row (idempotent on `(user, token)`).

### `GET /api/v1/saved-cards`
Returns the caller's active saved cards, default-first. Auth: `KYC_TIER_0`.

### `POST /api/v1/saved-cards/{cardId}/set-default`
Marks one card as the default. Auth: `KYC_TIER_0`.

### `DELETE /api/v1/saved-cards/{cardId}`
Soft-deletes the card. Auth: `KYC_TIER_0`.

### Paying a contribution with a saved card
`POST /api/v1/groups/{groupId}/contributions` now accepts `paymentMethod: CARD_TOKEN` with an optional `savedCardId`:
```json
{"paymentMethod": "CARD_TOKEN", "savedCardId": "…"}
```
If `savedCardId` is omitted, the caller's default card is used. On success the contribution row transitions straight to PAID via the normal `markPaid` flow (wallet credit + ledger + trust event + notification). On failure the row is marked FAILED with `failureReason`.

### Sandbox testing notes
- Monnify's **Charge Card Token** endpoint requires PCI-DSS certification on live merchants and sandbox activation via `integrations@monnify.com` before it accepts real charges.
- The `local` profile stub returns SUCCESS immediately so the demo works end-to-end without waiting on activation.
- Rare case: `paymentStatus: OTP_AUTHORIZATION_REQUIRED` is surfaced as a distinct exception with the message "Card issuer requires OTP authorization. Use full checkout for this payment." — the frontend prompts the member to fall back.
- Idempotency: every charge uses `esusu-cardpay-{contributionUUID}` as the Monnify `paymentReference`, so retries against the same contribution reuse the original Monnify transaction.

---

## P7 — Transaction Splitting / SubAccount (Cheat Sheet §4)

Group creators register beneficiary sub-accounts that Monnify can route portions of payments to via `incomeSplitConfig`. Ajo story: platform fee routing, or a group with multiple beneficiaries per contribution.

### `POST /api/v1/groups/{groupId}/sub-accounts`
Registers a group-scoped sub-account. Auth: `KYC_TIER_2` (only creator). Body:
```json
{
  "label": "Platform fee account",
  "bankCode": "058",
  "accountNumber": "0068687503",
  "email": "platform@esusu.test",
  "defaultSplitPercentage": 2.5
}
```
Returns the persisted sub-account including Monnify's `subAccountCode` (looks like `MFY_SUB_XXXXXX`).

### `GET /api/v1/groups/{groupId}/sub-accounts`
Group-scoped listing. Auth: `KYC_TIER_0` (with service-layer creator check).

### `POST /api/v1/users/me/sub-accounts`
Registers a user-scoped sub-account (personal payout target). Auth: `KYC_TIER_1`. Same body as group-scoped.

### `GET /api/v1/users/me/sub-accounts`
Caller's user-scoped sub-accounts. Auth: `KYC_TIER_0`.

### `DELETE /api/v1/sub-accounts/{subAccountId}`
Removes the sub-account (delete at Monnify + soft-delete locally). Tolerates Monnify errors and still removes the local record. Auth: `KYC_TIER_1`.

### Ownership model
The DB CHECK constraint (`sa_owner_xor`) enforces exactly one of `group_id` or `user_id`. The two create endpoints exist so ownership is unambiguous at the API boundary — you can't accidentally register a sub-account with no owner.

### Sandbox testing notes
- Sub-accounts are **not enabled by default** on any Monnify merchant. Contact `integrations@monnify.com` stating the use case to activate them on both sandbox and live.
- The `local` profile stub returns a `MFY_SUB_LOCAL_XXXXX` code so the demo runs end-to-end.
- Monnify's Create endpoint accepts an **array** on the request body — even a single sub-account is wrapped in a one-element array. This is handled internally by `MonnifySubAccountClient.create()`.
- Monnify's PUT/DELETE on this endpoint accept POST as a compatibility fallback — used here since the base client only exposes GET/POST.

---

## P8 — Offline Pay-ins with Payer Verification (Cheat Sheet §5 Value-Added)

Cash-only members walk into any Moniepoint agent with (a) the merchant's Monnify Offline Product code and (b) a `paymentRecipientId` we generated for them. The agent's terminal calls our Payer Verification endpoint synchronously; we return the member's name (plus the amount if Fixed). Agent collects cash. Monnify webhooks the completed `SUCCESSFUL_TRANSACTION` with `product.type = OFFLINE_PAYMENT_AGENT`.

### Merchant setup (required)
Offline Products are configured on the **Monnify dashboard**, not via API. Ajo requires:
1. Activation email to `integrations@monnify.com` with use case + indemnity language (Monnify's docs require this)
2. Once activated, create an Offline Product (Fixed / Variable / Invoice type) on the dashboard
3. Set `ESUSU_MONNIFY_OFFLINE_PRODUCT_CODE` in the backend env to that product's code
4. Set the payer-verify callback URL on the merchant's Monnify dashboard to `https://<your-host>/api/v1/monnify/payer-verification`

### `POST /api/v1/offline-payin/tokens`
Issue a cash-payment token. Auth: `KYC_TIER_1`. Body:
```json
{
  "groupId": "…",
  "amount": 5000,
  "expiryDate": "2026-07-30T23:59:59Z",
  "description": "Damilare — Family ajo",
  "reusable": false
}
```
All fields optional. `groupId` omitted → general top-up token. `amount` omitted → Variable-product token (payer chooses at the agent). Returns:
```json
{
  "id": "…",
  "monnifyProductCode": "P10101",
  "paymentRecipientId": "K7X2Y9AB4Z",
  "paymentRecipientDescription": "Damilare Ogunnaike — Family ajo",
  "amount": 5000,
  "status": "PENDING",
  "reusable": false,
  "expiryDate": "2026-07-30T23:59:59Z",
  "createdAt": "…"
}
```
The member gives `monnifyProductCode` + `paymentRecipientId` to the agent.

### `GET /api/v1/offline-payin/tokens`
Caller's tokens, newest-first. Auth: `KYC_TIER_0`.

### `POST /api/v1/offline-payin/tokens/{tokenId}/cancel`
Explicitly cancel a PENDING token. Refuses to cancel CONSUMED tokens (would be misleading). Auth: `KYC_TIER_1`.

### `POST /api/v1/monnify/payer-verification` (PUBLIC — Monnify callback)
The Monnify server calls this synchronously when an agent needs to identify a payer. **Do not call this from anywhere else.**

- Whitelisted in `SecurityConfig.PUBLIC_PATHS` alongside `/api/v1/webhooks/monnify`
- Body is HMAC-SHA512-signed via `monnify-signature` header (validated by the existing `WebhookSignatureVerifier`, same secret as regular webhooks)
- **ALWAYS returns HTTP 200** — even for bad signatures / unknown recipients — because 4xx would trigger a Monnify retry storm. Errors are conveyed via `responseCode: "01"` in the body.

Request from Monnify:
```json
{"productCode": "P10101", "paymentRecipientId": "K7X2Y9AB4Z"}
```
Successful response wire format (per Monnify docs):
```json
{
  "responseCode": "00",
  "responseMessage": "User details retrieved successfully.",
  "paymentRecipientId": "K7X2Y9AB4Z",
  "paymentRecipientDescription": "Damilare Ogunnaike — Family ajo",
  "amount": 5000
}
```
`amount` included only when the token has one (Fixed products). Error response:
```json
{"responseCode": "01", "responseMessage": "Unknown recipient", "paymentRecipientId": "…"}
```

### Webhook handling on cash payment
When the agent completes the collection, Monnify sends a `SUCCESSFUL_TRANSACTION` webhook with:
```json
{
  "product": {"type": "OFFLINE_PAYMENT_AGENT", "reference": "P10101"},
  "offlineProductInformation": {"paymentRecipientId": "K7X2Y9AB4Z"},
  "paymentMethod": "CASH",
  "amountPaid": 5000,
  "transactionReference": "MNFY|…"
}
```
Our `SuccessfulTransactionHandler` detects `product.type = OFFLINE_PAYMENT_AGENT` on an early branch, calls `OfflinePayinService.markConsumedByAgent(productCode, recipientId, transactionReference)`, then returns without touching the contribution lookup (offline payments don't have a pre-existing Contribution row). Idempotent: a repeat delivery on a CONSUMED non-reusable token is a no-op.

### Sandbox testing notes
- **Automated wallet crediting for offline payments is deferred to a next-session enhancement.** This session ships honest token-lifecycle tracking (PENDING → CONSUMED with the txn reference) — an operator can inspect consumed tokens via `GET /api/v1/offline-payin/tokens` and manually reconcile if needed for the demo.
- Monnify's sandbox lets you simulate the agent flow via a dashboard tool; some sandbox variants use `paymentSourceInformation.paymentRecipientId` instead of `offlineProductInformation.paymentRecipientId`. Our handler tries both.
- Idempotency: the composite unique index on `(monnify_product_code, payment_recipient_id)` prevents duplicate tokens; the `PENDING` → `CONSUMED` transition is guarded by the status check.
