package com.esusu.backend.wallet;

import com.esusu.backend.common.BaseEntity;
import com.esusu.backend.group.Group;
import com.esusu.backend.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * A Monnify wallet mirror (§7).
 *
 * <p>Every active group (and optionally each cooperative/business account)
 * gets its own Monnify wallet so balances are segregated at the provider
 * level. Users may also have wallets.
 *
 * <p><b>Monnify is the source of truth for {@code balance}.</b> This row
 * is a reconciled cache — the nightly reconciliation job (§7) compares
 * this against Monnify's wallet statement API and flags discrepancies
 * for manual review. Do not treat {@code balance} as authoritative for
 * disbursement decisions without a fresh sync.
 *
 * <p>Exactly one of {@code user} / {@code group} is set — enforced by
 * CHECK constraint in the migration.
 */
@Entity
@Table(name = "wallets")
public class Wallet extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id")
    private Group group;

    @Column(name = "monnify_wallet_reference", nullable = false, length = 255)
    private String monnifyWalletReference;

    /** Mirror of Monnify's reported balance at {@code lastSyncedAt}. */
    @Column(name = "balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal balance = BigDecimal.ZERO;

    /**
     * Portion of {@code balance} that has settled and is available for
     * payout. Unsettled funds cannot be paid out (§7 Settlement API).
     */
    @Column(name = "available_balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal availableBalance = BigDecimal.ZERO;

    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public Group getGroup() { return group; }
    public void setGroup(Group group) { this.group = group; }

    public String getMonnifyWalletReference() { return monnifyWalletReference; }
    public void setMonnifyWalletReference(String monnifyWalletReference) {
        this.monnifyWalletReference = monnifyWalletReference;
    }

    public BigDecimal getBalance() { return balance; }
    public void setBalance(BigDecimal balance) { this.balance = balance; }

    public BigDecimal getAvailableBalance() { return availableBalance; }
    public void setAvailableBalance(BigDecimal availableBalance) { this.availableBalance = availableBalance; }

    public Instant getLastSyncedAt() { return lastSyncedAt; }
    public void setLastSyncedAt(Instant lastSyncedAt) { this.lastSyncedAt = lastSyncedAt; }

    public long getVersion() { return version; }
}
