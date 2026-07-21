package com.esusu.backend.group;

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
import java.time.LocalDate;


@Entity
@Table(name = "groups")
public class Group extends BaseEntity {

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 16)
    private GroupType type;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "creator_id", nullable = false)
    private User creator;

    /** Money is always {@code NUMERIC(19,4)} + {@link BigDecimal} — never float / double. */
    @Column(name = "contribution_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal contributionAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "frequency", nullable = false, length = 16)
    private GroupFrequency frequency;

    @Column(name = "cycle_start_date", nullable = false)
    private LocalDate cycleStartDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private GroupStatus status = GroupStatus.ACTIVE;

    @Enumerated(EnumType.STRING)
    @Column(name = "visibility", nullable = false, length = 16)
    private GroupVisibility visibility = GroupVisibility.PRIVATE;

    /** Minimum trust score a user must have to join. Null = open to any tier-permitted user. */
    @Column(name = "min_trust_score")
    private Integer minTrustScore;

    /** Gates the Monnify International Payments flow (§5). Off by default. */
    @Column(name = "allows_international_contributions", nullable = false)
    private boolean allowsInternationalContributions = false;

    /** For TARGET groups: the amount that triggers payout. Null for ROTATING. */
    @Column(name = "target_amount", precision = 19, scale = 4)
    private BigDecimal targetAmount;

    /** For TARGET groups: the date that triggers payout if amount not yet reached. Null for ROTATING. */
    @Column(name = "target_date")
    private LocalDate targetDate;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    // ------------------------------------------------------------------------

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public GroupType getType() { return type; }
    public void setType(GroupType type) { this.type = type; }

    public User getCreator() { return creator; }
    public void setCreator(User creator) { this.creator = creator; }

    public BigDecimal getContributionAmount() { return contributionAmount; }
    public void setContributionAmount(BigDecimal contributionAmount) { this.contributionAmount = contributionAmount; }

    public GroupFrequency getFrequency() { return frequency; }
    public void setFrequency(GroupFrequency frequency) { this.frequency = frequency; }

    public LocalDate getCycleStartDate() { return cycleStartDate; }
    public void setCycleStartDate(LocalDate cycleStartDate) { this.cycleStartDate = cycleStartDate; }

    public GroupStatus getStatus() { return status; }
    public void setStatus(GroupStatus status) { this.status = status; }

    public GroupVisibility getVisibility() { return visibility; }
    public void setVisibility(GroupVisibility visibility) { this.visibility = visibility; }

    public Integer getMinTrustScore() { return minTrustScore; }
    public void setMinTrustScore(Integer minTrustScore) { this.minTrustScore = minTrustScore; }

    public boolean isAllowsInternationalContributions() { return allowsInternationalContributions; }
    public void setAllowsInternationalContributions(boolean allowsInternationalContributions) {
        this.allowsInternationalContributions = allowsInternationalContributions;
    }

    public BigDecimal getTargetAmount() { return targetAmount; }
    public void setTargetAmount(BigDecimal targetAmount) { this.targetAmount = targetAmount; }

    public LocalDate getTargetDate() { return targetDate; }
    public void setTargetDate(LocalDate targetDate) { this.targetDate = targetDate; }

    public long getVersion() { return version; }
}
