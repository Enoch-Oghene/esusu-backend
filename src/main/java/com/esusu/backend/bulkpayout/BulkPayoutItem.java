package com.esusu.backend.bulkpayout;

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
import java.util.UUID;

/**
 * One recipient row inside a {@link BulkPayout} batch. Corresponds to
 * a single entry in Monnify's {@code transactionList}. Item-level
 * status updates independently of the batch — Monnify's default
 * {@code onValidationFailure = CONTINUE} means some can succeed while
 * others fail.
 */
@Entity
@Table(name = "bulk_payout_items")
public class BulkPayoutItem extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bulk_payout_id", nullable = false)
    private BulkPayout bulkPayout;

    /** Optional link back to a User in our system (nullable — can send to any NUBAN). */
    @Column(name = "recipient_user_id")
    private UUID recipientUserId;

    @Column(name = "item_reference", nullable = false, length = 64)
    private String itemReference;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "narration", length = 100)
    private String narration;

    @Column(name = "destination_account_number", nullable = false, length = 20)
    private String destinationAccountNumber;

    @Column(name = "destination_bank_code", nullable = false, length = 16)
    private String destinationBankCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private BulkPayoutItemStatus status = BulkPayoutItemStatus.PENDING;

    @Column(name = "failure_reason", length = 512)
    private String failureReason;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public BulkPayout getBulkPayout() { return bulkPayout; }
    public void setBulkPayout(BulkPayout bulkPayout) { this.bulkPayout = bulkPayout; }

    public UUID getRecipientUserId() { return recipientUserId; }
    public void setRecipientUserId(UUID recipientUserId) { this.recipientUserId = recipientUserId; }

    public String getItemReference() { return itemReference; }
    public void setItemReference(String itemReference) { this.itemReference = itemReference; }

    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }

    public String getNarration() { return narration; }
    public void setNarration(String narration) { this.narration = narration; }

    public String getDestinationAccountNumber() { return destinationAccountNumber; }
    public void setDestinationAccountNumber(String destinationAccountNumber) { this.destinationAccountNumber = destinationAccountNumber; }

    public String getDestinationBankCode() { return destinationBankCode; }
    public void setDestinationBankCode(String destinationBankCode) { this.destinationBankCode = destinationBankCode; }

    public BulkPayoutItemStatus getStatus() { return status; }
    public void setStatus(BulkPayoutItemStatus status) { this.status = status; }

    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }

    public long getVersion() { return version; }
}
