package com.esusu.backend.reconciliation;

import com.esusu.backend.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A single discrepancy discovered during a reconciliation run (spec §12).
 *
 * <p>Findings are recorded, NEVER auto-corrected. A human resolves each
 * via the admin API, which stamps {@code resolved_at} + {@code resolution_note}.
 *
 * <p>{@code entity_id} is polymorphic (points at a contribution / payout
 * / loan) and therefore has no FK — same rationale as
 * {@code ledger_transactions.source_entity_id}. {@code entity_type}
 * discriminates.
 *
 * <p>{@code localState} and {@code upstreamState} are free-form TEXT
 * snapshots — human-readable enough for an operator to make a decision
 * without cross-referencing the row.
 */
@Entity
@Table(name = "reconciliation_findings")
public class ReconciliationFinding extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "run_id", nullable = false)
    private ReconciliationRun run;

    @Enumerated(EnumType.STRING)
    @Column(name = "entity_type", nullable = false, length = 32)
    private ReconciliationEntityType entityType;

    @Column(name = "entity_id")
    private UUID entityId;

    @Enumerated(EnumType.STRING)
    @Column(name = "finding_type", nullable = false, length = 48)
    private ReconciliationFindingType findingType;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 16)
    private ReconciliationSeverity severity = ReconciliationSeverity.WARN;

    @Column(name = "local_state", columnDefinition = "TEXT")
    private String localState;

    @Column(name = "upstream_state", columnDefinition = "TEXT")
    private String upstreamState;

    @Column(name = "detected_at", nullable = false)
    private Instant detectedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "resolution_note", length = 1024)
    private String resolutionNote;

    public ReconciliationRun getRun() { return run; }
    public void setRun(ReconciliationRun run) { this.run = run; }

    public ReconciliationEntityType getEntityType() { return entityType; }
    public void setEntityType(ReconciliationEntityType entityType) { this.entityType = entityType; }

    public UUID getEntityId() { return entityId; }
    public void setEntityId(UUID entityId) { this.entityId = entityId; }

    public ReconciliationFindingType getFindingType() { return findingType; }
    public void setFindingType(ReconciliationFindingType findingType) { this.findingType = findingType; }

    public ReconciliationSeverity getSeverity() { return severity; }
    public void setSeverity(ReconciliationSeverity severity) { this.severity = severity; }

    public String getLocalState() { return localState; }
    public void setLocalState(String localState) { this.localState = localState; }

    public String getUpstreamState() { return upstreamState; }
    public void setUpstreamState(String upstreamState) { this.upstreamState = upstreamState; }

    public Instant getDetectedAt() { return detectedAt; }
    public void setDetectedAt(Instant detectedAt) { this.detectedAt = detectedAt; }

    public Instant getResolvedAt() { return resolvedAt; }
    public void setResolvedAt(Instant resolvedAt) { this.resolvedAt = resolvedAt; }

    public String getResolutionNote() { return resolutionNote; }
    public void setResolutionNote(String resolutionNote) { this.resolutionNote = resolutionNote; }
}
