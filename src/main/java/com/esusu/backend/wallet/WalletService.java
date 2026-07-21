package com.esusu.backend.wallet;

import com.esusu.backend.group.Group;
import com.esusu.backend.user.User;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Wallet lifecycle: lazy provisioning + atomic credit / debit.
 *
 * <p>Design (per spec §3 comment on the wallets table): the wallet's
 * {@code balance} is a materialized cache; the append-only
 * {@code ledger_transactions} table is the audit source of truth. Every
 * balance change here is paired with a ledger row by the caller (see
 * {@link com.esusu.backend.ledger.LedgerService}). A future reconciliation
 * job will compare wallet balances against ledger sums and against
 * Monnify's own wallet API — never auto-correcting, only flagging.
 *
 * <p>{@code monnify_wallet_reference} is required by the schema but we
 * don't provision real Monnify wallets in Phase 6. Reference is
 * synthesized as {@code esusu-user-wallet-<uuid>} /
 * {@code esusu-group-wallet-<uuid>}; when Monnify's wallet API integration
 * lands (later phase), we overwrite it with the real reference after
 * a one-time backfill.
 *
 * <p>Amounts are always rescaled to 4 decimal places on write to match
 * the schema's {@code NUMERIC(19,4)} precision — same rationale as
 * Phase 5's 2-decimal Monnify normalization, just the opposite direction.
 */
@Service
@Profile("!test")
public class WalletService {

    private static final Logger log = LoggerFactory.getLogger(WalletService.class);

    private static final String USER_WALLET_REF_PREFIX = "esusu-user-wallet-";
    private static final String GROUP_WALLET_REF_PREFIX = "esusu-group-wallet-";

    private final WalletRepository wallets;

    public WalletService(WalletRepository wallets) {
        this.wallets = wallets;
    }

    /**
     * Returns the user's wallet, creating it on first access. Idempotent:
     * a second call returns the existing row untouched.
     */
    @Transactional
    public Wallet ensureFor(User user) {
        return wallets.findByUserId(user.getId()).orElseGet(() -> {
            Wallet w = new Wallet();
            w.setUser(user);
            w.setMonnifyWalletReference(USER_WALLET_REF_PREFIX + user.getId());
            w.setBalance(BigDecimal.ZERO);
            w.setAvailableBalance(BigDecimal.ZERO);
            wallets.save(w);
            log.info("Provisioned user wallet userId={} ref={}", user.getId(), w.getMonnifyWalletReference());
            return w;
        });
    }

    @Transactional
    public Wallet ensureFor(Group group) {
        return wallets.findByGroupId(group.getId()).orElseGet(() -> {
            Wallet w = new Wallet();
            w.setGroup(group);
            w.setMonnifyWalletReference(GROUP_WALLET_REF_PREFIX + group.getId());
            w.setBalance(BigDecimal.ZERO);
            w.setAvailableBalance(BigDecimal.ZERO);
            wallets.save(w);
            log.info("Provisioned group wallet groupId={} ref={}", group.getId(), w.getMonnifyWalletReference());
            return w;
        });
    }

    /**
     * Adds {@code amount} to the wallet's balance AND available_balance.
     * Uses {@code @Version} optimistic locking on the entity (Phase 1
     * baseline) to guarantee atomicity under concurrent writes: the
     * transaction retries at the JPA level if a version conflict is
     * detected.
     */
    @Transactional
    public void credit(Wallet w, BigDecimal amount) {
        BigDecimal delta = normalize(amount);
        w.setBalance(w.getBalance().add(delta));
        w.setAvailableBalance(w.getAvailableBalance().add(delta));
        wallets.save(w);
        log.info("Wallet CREDIT walletId={} amount={} newBalance={}", w.getId(), delta, w.getBalance());
    }

    /**
     * Removes {@code amount} from balance AND available_balance. Throws
     * if the debit would take balance negative — the DB CHECK constraint
     * would reject it anyway, but throwing here gives a specific error
     * before hitting the DB round-trip.
     */
    @Transactional
    public void debit(Wallet w, BigDecimal amount) {
        BigDecimal delta = normalize(amount);
        if (w.getAvailableBalance().compareTo(delta) < 0) {
            throw new IllegalStateException(
                    "Wallet " + w.getId() + " balance " + w.getAvailableBalance()
                            + " insufficient for debit of " + delta);
        }
        w.setBalance(w.getBalance().subtract(delta));
        w.setAvailableBalance(w.getAvailableBalance().subtract(delta));
        wallets.save(w);
        log.info("Wallet DEBIT walletId={} amount={} newBalance={}", w.getId(), delta, w.getBalance());
    }

    private BigDecimal normalize(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Wallet delta must be positive, got " + amount);
        }
        // NUMERIC(19,4) - keep 4dp so materialised balance matches ledger sums exactly.
        return amount.setScale(4, RoundingMode.HALF_UP);
    }
}
