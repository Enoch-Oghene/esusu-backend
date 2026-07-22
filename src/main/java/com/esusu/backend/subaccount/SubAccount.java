package com.esusu.backend.subaccount;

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
 * A Monnify sub-account tracked by Esusu. Either group-owned (fee
 * split on group payments) or user-owned (individual payout target).
 * A DB CHECK constraint enforces exactly one of {@link #group} or
 * {@link #user} being non-null.
 */
@Entity
@Table(name = "sub_accounts")
public class SubAccount extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id")
    private Group group;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @Column(name = "monnify_sub_account_code", nullable = false, length = 64)
    private String monnifySubAccountCode;

    @Column(name = "label", length = 100)
    private String label;

    @Column(name = "bank_code", nullable = false, length = 16)
    private String bankCode;

    @Column(name = "account_number", nullable = false, length = 20)
    private String accountNumber;

    @Column(name = "account_name", length = 100)
    private String accountName;

    @Column(name = "bank_name", length = 100)
    private String bankName;

    @Column(name = "email", length = 255)
    private String email;

    @Column(name = "default_split_percentage", precision = 5, scale = 2)
    private BigDecimal defaultSplitPercentage;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private SubAccountStatus status = SubAccountStatus.ACTIVE;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public Group getGroup() { return group; }
    public void setGroup(Group group) { this.group = group; }

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public String getMonnifySubAccountCode() { return monnifySubAccountCode; }
    public void setMonnifySubAccountCode(String monnifySubAccountCode) { this.monnifySubAccountCode = monnifySubAccountCode; }

    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }

    public String getBankCode() { return bankCode; }
    public void setBankCode(String bankCode) { this.bankCode = bankCode; }

    public String getAccountNumber() { return accountNumber; }
    public void setAccountNumber(String accountNumber) { this.accountNumber = accountNumber; }

    public String getAccountName() { return accountName; }
    public void setAccountName(String accountName) { this.accountName = accountName; }

    public String getBankName() { return bankName; }
    public void setBankName(String bankName) { this.bankName = bankName; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public BigDecimal getDefaultSplitPercentage() { return defaultSplitPercentage; }
    public void setDefaultSplitPercentage(BigDecimal defaultSplitPercentage) { this.defaultSplitPercentage = defaultSplitPercentage; }

    public SubAccountStatus getStatus() { return status; }
    public void setStatus(SubAccountStatus status) { this.status = status; }

    public Instant getDeletedAt() { return deletedAt; }
    public void setDeletedAt(Instant deletedAt) { this.deletedAt = deletedAt; }

    public long getVersion() { return version; }
}
