package com.esusu.backend.notification;

import java.util.Map;

/**
 * Renders the payload text for a notification given its
 * {@link NotificationType} and event context.
 *
 * <p>Templates live here as Java strings rather than a template file
 * because Phase 8's set is small (~15 types) and inline strings are
 * easier to read during code review than a separate resource. When the
 * template count grows past 30 or the marketing team wants CMS control,
 * swap in Freemarker/Handlebars — the {@link #render} signature is
 * template-engine-agnostic.
 *
 * <p>Channel is not a parameter yet: Phase 8 uses the same rendered
 * string for every channel of the same type. Channel-specific formatting
 * (rich HTML for email, JSON body for push) is a natural next step.
 */
public final class NotificationRenderer {

    private NotificationRenderer() {}

    public static String render(NotificationType type, Map<String, String> ctx) {
        return switch (type) {
            case CONTRIBUTION_RECEIVED -> "Your contribution of NGN " + get(ctx, "amount")
                    + " to " + get(ctx, "groupName") + " has been received.";
            case CONTRIBUTION_DUE -> "Your contribution of NGN " + get(ctx, "amount")
                    + " to " + get(ctx, "groupName") + " is due on " + get(ctx, "dueDate") + ".";

            case PAYOUT_SCHEDULED -> "Your payout of NGN " + get(ctx, "amount")
                    + " from " + get(ctx, "groupName") + " is scheduled for " + get(ctx, "date") + ".";
            case PAYOUT_COMPLETED -> "Your payout of NGN " + get(ctx, "amount")
                    + " from " + get(ctx, "groupName") + " has been sent.";
            case PAYOUT_OTP_REQUIRED -> "Action required: an OTP is needed to authorise the payout from "
                    + get(ctx, "groupName") + ".";

            case LOAN_REQUESTED -> "New loan request: "
                    + get(ctx, "borrowerName") + " requested NGN " + get(ctx, "amount")
                    + " from " + get(ctx, "groupName") + ".";
            case LOAN_APPROVED -> "Your loan of NGN " + get(ctx, "amount")
                    + " from " + get(ctx, "groupName") + " has been approved. "
                    + get(ctx, "termMonths") + " installments will be created.";
            case LOAN_REJECTED -> "Your loan request for NGN " + get(ctx, "amount")
                    + " from " + get(ctx, "groupName") + " was declined.";
            case LOAN_DISBURSED -> "Your loan of NGN " + get(ctx, "amount")
                    + " has been disbursed to your wallet.";
            case LOAN_REPAID -> "Congratulations - your loan from " + get(ctx, "groupName")
                    + " is fully repaid. Your trust score has increased.";
            case LOAN_REPAYMENT_DUE -> "Loan repayment of NGN " + get(ctx, "amount")
                    + " is due on " + get(ctx, "dueDate") + ".";

            case GROUP_JOIN_REQUESTED -> get(ctx, "requesterName") + " has requested to join "
                    + get(ctx, "groupName") + ".";
            case GROUP_MEMBER_APPROVED -> "You have been approved as a member of "
                    + get(ctx, "groupName") + ".";
            case GROUP_MEMBER_REJECTED -> "Your request to join " + get(ctx, "groupName")
                    + " was declined.";

            case KYC_STATUS_CHANGED -> "Your KYC status changed to " + get(ctx, "tier") + ".";
            case SUSPICIOUS_LOGIN -> "New login detected from an unfamiliar device.";
        };
    }

    private static String get(Map<String, String> ctx, String key) {
        String v = ctx.get(key);
        return v == null ? "-" : v;
    }
}
