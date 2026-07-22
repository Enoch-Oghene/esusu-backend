package com.esusu.backend.mandate;

import com.esusu.backend.common.BaseEntity;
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
 * A single debit call against a mandate. Persisted so we can:
 *  - Reconcile per-debit outcomes against Monnify's records
 *  - Prove idempotency on retries (unique index on {@code payment_reference})
 *  - Trace back from a Contribution or Loan repayment to the exact
 *    mandate debit that funded it via {@link #contributionId} /
 *    {@link #loanId}.
 */
@Entity
@Table(name = "direct_debit_mandate_debits")
public class MandateDebit extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "mandate_id", nullable = false)
    private DirectDebitMandate mandate;

    /** Our merchant-supplied idempotency key on Monnify's debit endpoint. */
    @Column(name = "payment_reference", nullable = false, length = 64)
    private String paymentReference;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "narration", length = 255)
    private String narration;

    /** Monnify transaction reference on the debit result. */
    @Column(name = "monnify_txn_ref", length = 255)
    private String monnifyTxnRef;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private MandateDebitStatus status = MandateDebitStatus.PENDING;

    @Column(name = "failure_reason", length = 512)
    private String failureReason;

    /** Nullable; set when the debit funded a specific Contribution row. */
    @Column(name = "contribution_id")
    private UUID contributionId;

    /** Nullable; set when the debit was a loan repayment. */
    @Column(name = "loan_id")
    private UUID loanId;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public DirectDebitMandate getMandate() { return mandate; }
    public void setMandate(DirectDebitMandate mandate) { this.mandate = mandate; }

    public String getPaymentReference() { return paymentReference; }
    public void setPaymentReference(String paymentReference) { this.paymentReference = paymentReference; }

    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }

    public String getNarration() { return narration; }
    public void setNarration(String narration) { this.narration = narration; }

    public String getMonnifyTxnRef() { return monnifyTxnRef; }
    public void setMonnifyTxnRef(String monnifyTxnRef) { this.monnifyTxnRef = monnifyTxnRef; }

    public MandateDebitStatus getStatus() { return status; }
    public void setStatus(MandateDebitStatus status) { this.status = status; }

    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }

    public UUID getContributionId() { return contributionId; }
    public void setContributionId(UUID contributionId) { this.contributionId = contributionId; }

    public UUID getLoanId() { return loanId; }
    public void setLoanId(UUID loanId) { this.loanId = loanId; }

    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }

    public long getVersion() { return version; }
}
