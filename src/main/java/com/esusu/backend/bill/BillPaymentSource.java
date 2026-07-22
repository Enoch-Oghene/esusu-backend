package com.esusu.backend.bill;

/**
 * Which wallet funds a bill payment. Determines who's authorized to
 * initiate the flow (personal → contributor, group → admin/creator)
 * and which wallet gets debited on VALIDATION → VEND success.
 *
 * <p>Encoded on the {@code bill_payments.payment_source} column and paired
 * with the {@code bill_payments.group_id} column via a DB check
 * constraint (see V19 migration): {@code GROUP_WALLET} rows must have a
 * group; {@code PERSONAL_WALLET} rows must not.
 */
public enum BillPaymentSource {
    /** Debits {@code bill_payments.user_id}'s own wallet. Requires KYC_TIER_1. */
    PERSONAL_WALLET,

    /**
     * Debits the group's wallet ({@code bill_payments.group_id}). Only the
     * group creator (admin) can initiate this. Requires KYC_TIER_2 — same
     * gate as regular group payouts, since money is leaving the group
     * treasury to a third-party biller.
     */
    GROUP_WALLET
}
