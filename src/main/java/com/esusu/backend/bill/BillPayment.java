package com.esusu.backend.bill;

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


@Entity
@Table(name = "bill_payments")
public class BillPayment extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /**
     * Only populated when {@link #paymentSource} == {@code GROUP_WALLET}
     * (V19 CHECK constraint enforces the coupling). For personal-wallet
     * bills this is null.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "group_id")
    private Group group;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_source", nullable = false, length = 16)
    private BillPaymentSource paymentSource = BillPaymentSource.PERSONAL_WALLET;

    @Enumerated(EnumType.STRING)
    @Column(name = "biller_type", nullable = false, length = 16)
    private BillerType billerType;

    /** Monnify biller identifier — from the cached biller catalog (§8). */
    @Column(name = "biller_code", nullable = false, length = 64)
    private String billerCode;

    /** Monnify product identifier within the biller (e.g. a specific data bundle). */
    @Column(name = "product_code", length = 64)
    private String productCode;

    /** e.g. meter number, phone number, decoder smartcard number. */
    @Column(name = "customer_reference", nullable = false, length = 128)
    private String customerReference;

    /** Populated on the pre-payment validation call — e.g. resolved meter-holder name. */
    @Column(name = "customer_name", length = 255)
    private String customerName;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private BillPaymentStatus status = BillPaymentStatus.PENDING_VALIDATION;

    /** Monnify's own reference for the bill purchase. */
    @Column(name = "monnify_reference", length = 255)
    private String monnifyReference;

    /**
     * Our merchant-supplied idempotency key on Monnify's {@code vend}
     * endpoint. Unique (partial) index on the column so a retry with
     * the same vend reference is safe. Populated by
     * {@code BillPaymentService.vend()}.
     */
    @Column(name = "vend_reference", length = 64)
    private String vendReference;

    /**
     * The Monnify-issued validation reference from the {@code validate-customer}
     * response. Only populated when the product's {@code vendInstruction.requireValidationRef}
     * is {@code true} — for those products the value MUST be echoed back
     * on the {@code vend} call. For OPEN-price products (e.g. airtime),
     * this stays null and is omitted from the vend request.
     */
    @Column(name = "validation_reference", length = 128)
    private String validationReference;

    /** Token or voucher returned by the biller (for prepaid electricity, airtime, etc.). */
    @Column(name = "delivery_token", length = 255)
    private String deliveryToken;

    @Column(name = "validated_at")
    private Instant validatedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "failure_reason", length = 512)
    private String failureReason;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public Group getGroup() { return group; }
    public void setGroup(Group group) { this.group = group; }

    public BillPaymentSource getPaymentSource() { return paymentSource; }
    public void setPaymentSource(BillPaymentSource paymentSource) { this.paymentSource = paymentSource; }

    public BillerType getBillerType() { return billerType; }
    public void setBillerType(BillerType billerType) { this.billerType = billerType; }

    public String getBillerCode() { return billerCode; }
    public void setBillerCode(String billerCode) { this.billerCode = billerCode; }

    public String getProductCode() { return productCode; }
    public void setProductCode(String productCode) { this.productCode = productCode; }

    public String getCustomerReference() { return customerReference; }
    public void setCustomerReference(String customerReference) { this.customerReference = customerReference; }

    public String getCustomerName() { return customerName; }
    public void setCustomerName(String customerName) { this.customerName = customerName; }

    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }

    public BillPaymentStatus getStatus() { return status; }
    public void setStatus(BillPaymentStatus status) { this.status = status; }

    public String getMonnifyReference() { return monnifyReference; }
    public void setMonnifyReference(String monnifyReference) { this.monnifyReference = monnifyReference; }

    public String getVendReference() { return vendReference; }
    public void setVendReference(String vendReference) { this.vendReference = vendReference; }

    public String getValidationReference() { return validationReference; }
    public void setValidationReference(String validationReference) { this.validationReference = validationReference; }

    public String getDeliveryToken() { return deliveryToken; }
    public void setDeliveryToken(String deliveryToken) { this.deliveryToken = deliveryToken; }

    public Instant getValidatedAt() { return validatedAt; }
    public void setValidatedAt(Instant validatedAt) { this.validatedAt = validatedAt; }

    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }

    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }

    public long getVersion() { return version; }
}
