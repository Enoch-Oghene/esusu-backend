package com.esusu.backend.offlinepayin;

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

/**
 * A cash-payment token — the {@code paymentRecipientId} a member takes
 * to a Moniepoint agent, paired with the merchant's Offline Product
 * code Monnify configured on the dashboard. When the agent's terminal
 * calls our payer-verification endpoint with this pair, we return the
 * member's name (and, for Fixed products, the amount). The agent
 * collects cash and Monnify webhooks us with a
 * {@code SUCCESSFUL_TRANSACTION} event carrying
 * {@code product.type = OFFLINE_PAYMENT_AGENT}.
 */
@Entity
@Table(name = "offline_payment_tokens")
public class OfflinePaymentToken extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** Nullable — a token can be group-scoped or a general top-up. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id")
    private Group group;

    @Column(name = "monnify_product_code", nullable = false, length = 64)
    private String monnifyProductCode;

    @Column(name = "payment_recipient_id", nullable = false, length = 32)
    private String paymentRecipientId;

    @Column(name = "payment_recipient_description", nullable = false, length = 255)
    private String paymentRecipientDescription;

    /** Nullable — Variable-product tokens leave the amount to the payer. */
    @Column(name = "amount", precision = 19, scale = 4)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private OfflinePaymentTokenStatus status = OfflinePaymentTokenStatus.PENDING;

    @Column(name = "reusable", nullable = false)
    private boolean reusable;

    @Column(name = "expiry_date")
    private Instant expiryDate;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Column(name = "consumed_txn_reference", length = 255)
    private String consumedTxnReference;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public Group getGroup() { return group; }
    public void setGroup(Group group) { this.group = group; }

    public String getMonnifyProductCode() { return monnifyProductCode; }
    public void setMonnifyProductCode(String monnifyProductCode) { this.monnifyProductCode = monnifyProductCode; }

    public String getPaymentRecipientId() { return paymentRecipientId; }
    public void setPaymentRecipientId(String paymentRecipientId) { this.paymentRecipientId = paymentRecipientId; }

    public String getPaymentRecipientDescription() { return paymentRecipientDescription; }
    public void setPaymentRecipientDescription(String paymentRecipientDescription) { this.paymentRecipientDescription = paymentRecipientDescription; }

    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }

    public OfflinePaymentTokenStatus getStatus() { return status; }
    public void setStatus(OfflinePaymentTokenStatus status) { this.status = status; }

    public boolean isReusable() { return reusable; }
    public void setReusable(boolean reusable) { this.reusable = reusable; }

    public Instant getExpiryDate() { return expiryDate; }
    public void setExpiryDate(Instant expiryDate) { this.expiryDate = expiryDate; }

    public Instant getConsumedAt() { return consumedAt; }
    public void setConsumedAt(Instant consumedAt) { this.consumedAt = consumedAt; }

    public String getConsumedTxnReference() { return consumedTxnReference; }
    public void setConsumedTxnReference(String consumedTxnReference) { this.consumedTxnReference = consumedTxnReference; }

    public long getVersion() { return version; }
}
