package com.esusu.backend.ledger;

import com.esusu.backend.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;


@Entity
@Table(name = "ledger_transactions")
public class LedgerTransaction extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "source_entity_type", nullable = false, length = 32)
    private LedgerSourceType sourceEntityType;

    @Column(name = "source_entity_id", nullable = false)
    private UUID sourceEntityId;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "direction", nullable = false, length = 16)
    private TransactionDirection direction;

    @Column(name = "monnify_reference", length = 255)
    private String monnifyReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private LedgerTransactionStatus status = LedgerTransactionStatus.PENDING;

    /** Free-text description for reconciliation reports and audit — e.g. "Group cycle 3 payout". */
    @Column(name = "description", length = 512)
    private String description;

    public LedgerSourceType getSourceEntityType() { return sourceEntityType; }
    public void setSourceEntityType(LedgerSourceType sourceEntityType) { this.sourceEntityType = sourceEntityType; }

    public UUID getSourceEntityId() { return sourceEntityId; }
    public void setSourceEntityId(UUID sourceEntityId) { this.sourceEntityId = sourceEntityId; }

    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }

    public TransactionDirection getDirection() { return direction; }
    public void setDirection(TransactionDirection direction) { this.direction = direction; }

    public String getMonnifyReference() { return monnifyReference; }
    public void setMonnifyReference(String monnifyReference) { this.monnifyReference = monnifyReference; }

    public LedgerTransactionStatus getStatus() { return status; }
    public void setStatus(LedgerTransactionStatus status) { this.status = status; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
}
