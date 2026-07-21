package com.esusu.backend.loan;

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
@Table(name = "loans")
public class Loan extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** Optional — set for group-guaranteed loans. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id")
    private Group group;

    @Column(name = "principal", nullable = false, precision = 19, scale = 4)
    private BigDecimal principal;

    /** Annual interest rate as a decimal (e.g. 0.15 = 15%). */
    @Column(name = "interest_rate", nullable = false, precision = 6, scale = 4)
    private BigDecimal interestRate;

    /** Total number of repayment installments in the schedule. */
    @Column(name = "term_months", nullable = false)
    private int termMonths;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private LoanStatus status = LoanStatus.PENDING_APPROVAL;

    @Column(name = "disbursed_at")
    private Instant disbursedAt;

    /** Monnify Single Transfer reference used to disburse this loan. */
    @Column(name = "monnify_disbursement_reference", length = 255)
    private String monnifyDisbursementReference;

    /**
     * Counter incremented each time a scheduled repayment fails and the
     * mandate retry limit is exhausted. Loan flips to DEFAULTED when this
     * hits the configured threshold (§9).
     */
    @Column(name = "missed_repayment_count", nullable = false)
    private int missedRepaymentCount = 0;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public Group getGroup() { return group; }
    public void setGroup(Group group) { this.group = group; }

    public BigDecimal getPrincipal() { return principal; }
    public void setPrincipal(BigDecimal principal) { this.principal = principal; }

    public BigDecimal getInterestRate() { return interestRate; }
    public void setInterestRate(BigDecimal interestRate) { this.interestRate = interestRate; }

    public int getTermMonths() { return termMonths; }
    public void setTermMonths(int termMonths) { this.termMonths = termMonths; }

    public LoanStatus getStatus() { return status; }
    public void setStatus(LoanStatus status) { this.status = status; }

    public Instant getDisbursedAt() { return disbursedAt; }
    public void setDisbursedAt(Instant disbursedAt) { this.disbursedAt = disbursedAt; }

    public String getMonnifyDisbursementReference() { return monnifyDisbursementReference; }
    public void setMonnifyDisbursementReference(String monnifyDisbursementReference) {
        this.monnifyDisbursementReference = monnifyDisbursementReference;
    }

    public int getMissedRepaymentCount() { return missedRepaymentCount; }
    public void setMissedRepaymentCount(int missedRepaymentCount) { this.missedRepaymentCount = missedRepaymentCount; }

    public long getVersion() { return version; }
}
