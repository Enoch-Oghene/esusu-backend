package com.esusu.backend.bulkpayout;

import com.esusu.backend.common.BaseEntity;
import com.esusu.backend.group.Group;
import com.esusu.backend.user.User;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * A single "distribute the pot" event for a group. Aggregates N
 * {@link BulkPayoutItem} rows, each of which is one wire on Monnify's
 * side. See {@link BulkPayoutStatus} for the batch lifecycle.
 */
@Entity
@Table(name = "bulk_payouts")
public class BulkPayout extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "group_id", nullable = false)
    private Group group;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "initiated_by_user_id", nullable = false)
    private User initiatedBy;

    /** Idempotency anchor on Monnify's initiate call. */
    @Column(name = "batch_reference", nullable = false, length = 64)
    private String batchReference;

    @Column(name = "title", length = 100)
    private String title;

    @Column(name = "narration", length = 255)
    private String narration;

    @Column(name = "source_account_number", length = 20)
    private String sourceAccountNumber;

    /** Sum of item amounts, cached at insert for the list view. */
    @Column(name = "total_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal totalAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private BulkPayoutStatus status = BulkPayoutStatus.PENDING;

    @Column(name = "monnify_batch_status", length = 32)
    private String monnifyBatchStatus;

    @Column(name = "total_txns")
    private Integer totalTxns;

    @Column(name = "successful_txns")
    private Integer successfulTxns;

    @Column(name = "failed_txns")
    private Integer failedTxns;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "failure_reason", length = 512)
    private String failureReason;

    @OneToMany(mappedBy = "bulkPayout", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("createdAt ASC")
    private List<BulkPayoutItem> items = new ArrayList<>();

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public Group getGroup() { return group; }
    public void setGroup(Group group) { this.group = group; }

    public User getInitiatedBy() { return initiatedBy; }
    public void setInitiatedBy(User initiatedBy) { this.initiatedBy = initiatedBy; }

    public String getBatchReference() { return batchReference; }
    public void setBatchReference(String batchReference) { this.batchReference = batchReference; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getNarration() { return narration; }
    public void setNarration(String narration) { this.narration = narration; }

    public String getSourceAccountNumber() { return sourceAccountNumber; }
    public void setSourceAccountNumber(String sourceAccountNumber) { this.sourceAccountNumber = sourceAccountNumber; }

    public BigDecimal getTotalAmount() { return totalAmount; }
    public void setTotalAmount(BigDecimal totalAmount) { this.totalAmount = totalAmount; }

    public BulkPayoutStatus getStatus() { return status; }
    public void setStatus(BulkPayoutStatus status) { this.status = status; }

    public String getMonnifyBatchStatus() { return monnifyBatchStatus; }
    public void setMonnifyBatchStatus(String monnifyBatchStatus) { this.monnifyBatchStatus = monnifyBatchStatus; }

    public Integer getTotalTxns() { return totalTxns; }
    public void setTotalTxns(Integer totalTxns) { this.totalTxns = totalTxns; }

    public Integer getSuccessfulTxns() { return successfulTxns; }
    public void setSuccessfulTxns(Integer successfulTxns) { this.successfulTxns = successfulTxns; }

    public Integer getFailedTxns() { return failedTxns; }
    public void setFailedTxns(Integer failedTxns) { this.failedTxns = failedTxns; }

    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }

    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }

    public List<BulkPayoutItem> getItems() { return items; }

    public void addItem(BulkPayoutItem item) {
        items.add(item);
        item.setBulkPayout(this);
    }

    public long getVersion() { return version; }
}
