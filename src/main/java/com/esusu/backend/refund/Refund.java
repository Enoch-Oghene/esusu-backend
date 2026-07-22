package com.esusu.backend.refund;

import com.esusu.backend.common.BaseEntity;
import com.esusu.backend.group.Group;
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
import java.util.UUID;

/**
 * A refund against a prior Monnify collection. Persisted so we can:
 *  - Prove idempotency on retries via unique {@link #refundReference}
 *  - Reconcile the group-wallet debit against Monnify's own records
 *  - Show refund history in the admin group view
 *
 * <p>The link back to the original {@code Contribution} is a soft
 * reference (UUID column, no FK) so archival of old contributions
 * doesn't erase refund history.
 */
@Entity
@Table(name = "refunds")
public class Refund extends BaseEntity {

    /** Soft reference to the refunded Contribution (nullable). */
    @Column(name = "contribution_id")
    private UUID contributionId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "group_id", nullable = false)
    private Group group;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "initiated_by_user_id", nullable = false)
    private User initiatedBy;

    /** Idempotency anchor on Monnify initiate-refund. */
    @Column(name = "refund_reference", nullable = false, length = 64)
    private String refundReference;

    /** Original Monnify txn reference the refund is for. */
    @Column(name = "transaction_reference", nullable = false, length = 255)
    private String transactionReference;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    /** Monnify limits refundReason to 64 chars. */
    @Column(name = "reason", length = 64)
    private String reason;

    /** Monnify limits customerNote to 16 chars — hard cap. */
    @Column(name = "customer_note", length = 16)
    private String customerNote;

    @Column(name = "destination_account_number", length = 20)
    private String destinationAccountNumber;

    @Column(name = "destination_account_bank_code", length = 16)
    private String destinationAccountBankCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private RefundStatus status = RefundStatus.PENDING;

    @Column(name = "monnify_refund_status", length = 32)
    private String monnifyRefundStatus;

    @Column(name = "monnify_refund_type", length = 32)
    private String monnifyRefundType;

    @Column(name = "monnify_comment", length = 512)
    private String monnifyComment;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "failure_reason", length = 512)
    private String failureReason;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public UUID getContributionId() { return contributionId; }
    public void setContributionId(UUID contributionId) { this.contributionId = contributionId; }

    public Group getGroup() { return group; }
    public void setGroup(Group group) { this.group = group; }

    public User getInitiatedBy() { return initiatedBy; }
    public void setInitiatedBy(User initiatedBy) { this.initiatedBy = initiatedBy; }

    public String getRefundReference() { return refundReference; }
    public void setRefundReference(String refundReference) { this.refundReference = refundReference; }

    public String getTransactionReference() { return transactionReference; }
    public void setTransactionReference(String transactionReference) { this.transactionReference = transactionReference; }

    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public String getCustomerNote() { return customerNote; }
    public void setCustomerNote(String customerNote) { this.customerNote = customerNote; }

    public String getDestinationAccountNumber() { return destinationAccountNumber; }
    public void setDestinationAccountNumber(String destinationAccountNumber) { this.destinationAccountNumber = destinationAccountNumber; }

    public String getDestinationAccountBankCode() { return destinationAccountBankCode; }
    public void setDestinationAccountBankCode(String destinationAccountBankCode) { this.destinationAccountBankCode = destinationAccountBankCode; }

    public RefundStatus getStatus() { return status; }
    public void setStatus(RefundStatus status) { this.status = status; }

    public String getMonnifyRefundStatus() { return monnifyRefundStatus; }
    public void setMonnifyRefundStatus(String monnifyRefundStatus) { this.monnifyRefundStatus = monnifyRefundStatus; }

    public String getMonnifyRefundType() { return monnifyRefundType; }
    public void setMonnifyRefundType(String monnifyRefundType) { this.monnifyRefundType = monnifyRefundType; }

    public String getMonnifyComment() { return monnifyComment; }
    public void setMonnifyComment(String monnifyComment) { this.monnifyComment = monnifyComment; }

    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }

    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }

    public long getVersion() { return version; }
}
