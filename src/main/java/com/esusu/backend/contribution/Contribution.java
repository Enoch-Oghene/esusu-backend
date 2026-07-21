package com.esusu.backend.contribution;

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
import java.time.LocalDate;

@Entity
@Table(name = "contributions")
public class Contribution extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "group_id", nullable = false)
    private Group group;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private ContributionStatus status = ContributionStatus.PENDING;

    @Column(name = "monnify_transaction_reference", length = 255)
    private String monnifyTransactionReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", length = 32)
    private PaymentMethod paymentMethod;

    // ---- International Payments fields (§5) --------------------------------

    /** e.g. "USD", "GBP". Null for domestic. */
    @Column(name = "original_currency", length = 8)
    private String originalCurrency;

    /** Foreign-currency amount actually charged to the card. Null for domestic. */
    @Column(name = "original_amount", precision = 19, scale = 4)
    private BigDecimal originalAmount;

    /** FX rate applied by Monnify at settlement. Null for domestic. */
    @Column(name = "fx_rate", precision = 19, scale = 8)
    private BigDecimal fxRate;

    /** Reason string returned by Monnify on failure — e.g. "INSUFFICIENT_FUNDS", "MANDATE_REVOKED" (§5 Direct Debit). */
    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    // ------------------------------------------------------------------------

    public Group getGroup() { return group; }
    public void setGroup(Group group) { this.group = group; }

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }

    public LocalDate getDueDate() { return dueDate; }
    public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }

    public Instant getPaidAt() { return paidAt; }
    public void setPaidAt(Instant paidAt) { this.paidAt = paidAt; }

    public ContributionStatus getStatus() { return status; }
    public void setStatus(ContributionStatus status) { this.status = status; }

    public String getMonnifyTransactionReference() { return monnifyTransactionReference; }
    public void setMonnifyTransactionReference(String monnifyTransactionReference) {
        this.monnifyTransactionReference = monnifyTransactionReference;
    }

    public PaymentMethod getPaymentMethod() { return paymentMethod; }
    public void setPaymentMethod(PaymentMethod paymentMethod) { this.paymentMethod = paymentMethod; }

    public String getOriginalCurrency() { return originalCurrency; }
    public void setOriginalCurrency(String originalCurrency) { this.originalCurrency = originalCurrency; }

    public BigDecimal getOriginalAmount() { return originalAmount; }
    public void setOriginalAmount(BigDecimal originalAmount) { this.originalAmount = originalAmount; }

    public BigDecimal getFxRate() { return fxRate; }
    public void setFxRate(BigDecimal fxRate) { this.fxRate = fxRate; }

    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }

    public long getVersion() { return version; }
}
