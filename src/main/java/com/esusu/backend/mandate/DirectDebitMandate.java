package com.esusu.backend.mandate;

import com.esusu.backend.common.BaseEntity;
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

/**
 * Direct Debit mandate against a user's linked bank account. See
 * {@link MandateStatus} for the lifecycle. One user typically has
 * one {@code ACTIVATED} mandate at a time; a partial index in V20 makes
 * that lookup cheap.
 *
 * <p>The bank account fields live on this row (not on {@link User})
 * because a user could rotate banks and re-create a mandate — old
 * mandates keep their original bank for audit.
 */
@Entity
@Table(name = "direct_debit_mandates")
public class DirectDebitMandate extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** Our merchant-supplied idempotency anchor on the Monnify create call. */
    @Column(name = "merchant_reference", nullable = false, length = 64)
    private String merchantReference;

    /** Monnify's mandate code, populated on successful create response. */
    @Column(name = "monnify_mandate_code", length = 128)
    private String monnifyMandateCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private MandateStatus status = MandateStatus.PENDING;

    /** Ceiling on any single debit against this mandate. */
    @Column(name = "mandate_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal mandateAmount;

    @Column(name = "description", length = 255)
    private String description;

    @Column(name = "payer_account_number", nullable = false, length = 20)
    private String payerAccountNumber;

    @Column(name = "payer_account_bank_code", nullable = false, length = 16)
    private String payerAccountBankCode;

    @Column(name = "payer_account_name", length = 255)
    private String payerAccountName;

    /** Authorization URL from Monnify — customer opens it to authorize with their bank. */
    @Column(name = "authorization_link", length = 1024)
    private String authorizationLink;

    @Column(name = "authorization_message", length = 1024)
    private String authorizationMessage;

    @Column(name = "start_date")
    private Instant startDate;

    @Column(name = "end_date")
    private Instant endDate;

    @Column(name = "activated_at")
    private Instant activatedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "failure_reason", length = 512)
    private String failureReason;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public String getMerchantReference() { return merchantReference; }
    public void setMerchantReference(String merchantReference) { this.merchantReference = merchantReference; }

    public String getMonnifyMandateCode() { return monnifyMandateCode; }
    public void setMonnifyMandateCode(String monnifyMandateCode) { this.monnifyMandateCode = monnifyMandateCode; }

    public MandateStatus getStatus() { return status; }
    public void setStatus(MandateStatus status) { this.status = status; }

    public BigDecimal getMandateAmount() { return mandateAmount; }
    public void setMandateAmount(BigDecimal mandateAmount) { this.mandateAmount = mandateAmount; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getPayerAccountNumber() { return payerAccountNumber; }
    public void setPayerAccountNumber(String payerAccountNumber) { this.payerAccountNumber = payerAccountNumber; }

    public String getPayerAccountBankCode() { return payerAccountBankCode; }
    public void setPayerAccountBankCode(String payerAccountBankCode) { this.payerAccountBankCode = payerAccountBankCode; }

    public String getPayerAccountName() { return payerAccountName; }
    public void setPayerAccountName(String payerAccountName) { this.payerAccountName = payerAccountName; }

    public String getAuthorizationLink() { return authorizationLink; }
    public void setAuthorizationLink(String authorizationLink) { this.authorizationLink = authorizationLink; }

    public String getAuthorizationMessage() { return authorizationMessage; }
    public void setAuthorizationMessage(String authorizationMessage) { this.authorizationMessage = authorizationMessage; }

    public Instant getStartDate() { return startDate; }
    public void setStartDate(Instant startDate) { this.startDate = startDate; }

    public Instant getEndDate() { return endDate; }
    public void setEndDate(Instant endDate) { this.endDate = endDate; }

    public Instant getActivatedAt() { return activatedAt; }
    public void setActivatedAt(Instant activatedAt) { this.activatedAt = activatedAt; }

    public Instant getCancelledAt() { return cancelledAt; }
    public void setCancelledAt(Instant cancelledAt) { this.cancelledAt = cancelledAt; }

    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }

    public long getVersion() { return version; }
}
