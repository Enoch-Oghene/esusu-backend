package com.esusu.backend.payout;

import com.esusu.backend.common.BaseEntity;
import com.esusu.backend.group.Group;
import com.esusu.backend.user.BankAccount;
import com.esusu.backend.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * A payout from a group's collected pool to a recipient.
 *
 * <p>For ROTATING groups this is triggered automatically when a cycle's
 * pool is fully collected. For TARGET groups, when target amount or date
 * is reached (§6). Early exits and cancellations go through a separate
 * approval workflow.
 *
 * <p>The unique constraint on {@code monnifyTransferReference} is the
 * idempotency anchor — a retried disbursement submitted with the same
 * reference will be rejected at the DB, preventing double-payouts.
 */
@Entity
@Table(name = "payouts")
public class Payout extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "group_id", nullable = false)
    private Group group;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipient_user_id", nullable = false)
    private User recipientUser;

    /** Destination bank account for the disbursement. Null if paying via Paycode. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "destination_account_id")
    private BankAccount destinationAccount;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "scheduled_date", nullable = false)
    private LocalDate scheduledDate;

    @Column(name = "executed_at")
    private Instant executedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private PayoutStatus status = PayoutStatus.SCHEDULED;

    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false, length = 16)
    private PayoutMethod method = PayoutMethod.SINGLE_TRANSFER;

    @Column(name = "monnify_transfer_reference", length = 255)
    private String monnifyTransferReference;

    /** For PAYCODE payouts: the code shown to the recipient at agent cash-out. */
    @Column(name = "paycode", length = 64)
    private String paycode;

    /**
     * Set to true when a Monnify response indicates the transfer needs
     * OTP submission (§6 MFA/OTP flow). Cleared when OTP is submitted and
     * accepted.
     */
    @Column(name = "requires_otp", nullable = false)
    private boolean requiresOtp = false;

    /** Machine-readable failure code from Monnify — e.g. "D06" for IP-not-whitelisted (§6). */
    @Column(name = "failure_code", length = 32)
    private String failureCode;

    @Column(name = "failure_reason", length = 512)
    private String failureReason;

    /** Approval trail for early-exit / emergency payouts (§6). Null for automatic cycle payouts. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approved_by_user_id")
    private User approvedBy;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    // ------------------------------------------------------------------------

    public Group getGroup() { return group; }
    public void setGroup(Group group) { this.group = group; }

    public User getRecipientUser() { return recipientUser; }
    public void setRecipientUser(User recipientUser) { this.recipientUser = recipientUser; }

    public BankAccount getDestinationAccount() { return destinationAccount; }
    public void setDestinationAccount(BankAccount destinationAccount) { this.destinationAccount = destinationAccount; }

    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }

    public LocalDate getScheduledDate() { return scheduledDate; }
    public void setScheduledDate(LocalDate scheduledDate) { this.scheduledDate = scheduledDate; }

    public Instant getExecutedAt() { return executedAt; }
    public void setExecutedAt(Instant executedAt) { this.executedAt = executedAt; }

    public PayoutStatus getStatus() { return status; }
    public void setStatus(PayoutStatus status) { this.status = status; }

    public PayoutMethod getMethod() { return method; }
    public void setMethod(PayoutMethod method) { this.method = method; }

    public String getMonnifyTransferReference() { return monnifyTransferReference; }
    public void setMonnifyTransferReference(String monnifyTransferReference) {
        this.monnifyTransferReference = monnifyTransferReference;
    }

    public String getPaycode() { return paycode; }
    public void setPaycode(String paycode) { this.paycode = paycode; }

    public boolean isRequiresOtp() { return requiresOtp; }
    public void setRequiresOtp(boolean requiresOtp) { this.requiresOtp = requiresOtp; }

    public String getFailureCode() { return failureCode; }
    public void setFailureCode(String failureCode) { this.failureCode = failureCode; }

    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }

    public User getApprovedBy() { return approvedBy; }
    public void setApprovedBy(User approvedBy) { this.approvedBy = approvedBy; }

    public Instant getApprovedAt() { return approvedAt; }
    public void setApprovedAt(Instant approvedAt) { this.approvedAt = approvedAt; }

    public long getVersion() { return version; }
}
