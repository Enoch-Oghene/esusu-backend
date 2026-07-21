package com.esusu.backend.user;

import com.esusu.backend.common.BaseEntity;
import com.esusu.backend.group.Group;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * A Monnify Reserved Account provisioned for collection.
 *
 * <p>Exactly one of {@code user} or {@code group} is set — enforced by a
 * CHECK constraint in the migration. Users get {@link AccountType#PERSONAL}
 * accounts on signup (§5); groups get {@link AccountType#GROUP} accounts on
 * creation.
 *
 * <p>{@code monnifyAccountReference} is Monnify's own opaque identifier
 * and is unique globally per merchant contract.
 */
@Entity
@Table(name = "reserved_accounts")
public class ReservedAccount extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id")
    private Group group;

    @Column(name = "monnify_account_reference", nullable = false, length = 255, unique = true)
    private String monnifyAccountReference;

    @Column(name = "account_number", nullable = false, length = 32)
    private String accountNumber;

    @Column(name = "bank_name", nullable = false, length = 255)
    private String bankName;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", nullable = false, length = 16)
    private AccountType accountType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private ReservedAccountStatus status = ReservedAccountStatus.ACTIVE;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public Group getGroup() { return group; }
    public void setGroup(Group group) { this.group = group; }

    public String getMonnifyAccountReference() { return monnifyAccountReference; }
    public void setMonnifyAccountReference(String monnifyAccountReference) {
        this.monnifyAccountReference = monnifyAccountReference;
    }

    public String getAccountNumber() { return accountNumber; }
    public void setAccountNumber(String accountNumber) { this.accountNumber = accountNumber; }

    public String getBankName() { return bankName; }
    public void setBankName(String bankName) { this.bankName = bankName; }

    public AccountType getAccountType() { return accountType; }
    public void setAccountType(AccountType accountType) { this.accountType = accountType; }

    public ReservedAccountStatus getStatus() { return status; }
    public void setStatus(ReservedAccountStatus status) { this.status = status; }

    public long getVersion() { return version; }
}
