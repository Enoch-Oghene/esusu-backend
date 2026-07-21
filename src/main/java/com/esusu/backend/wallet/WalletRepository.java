package com.esusu.backend.wallet;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * JPA repository for {@link Wallet}. Both user and group wallets share
 * this repository — the {@code owner_xor} CHECK constraint at the DB
 * enforces that any given row belongs to exactly one owner.
 *
 * <p>Access paths:
 * <ul>
 *   <li>{@link #findByUserId} — one wallet per user, or empty if not lazy-created yet</li>
 *   <li>{@link #findByGroupId} — one wallet per group</li>
 *   <li>{@link JpaRepository#findById} — by wallet id, used from ledger cross-refs</li>
 * </ul>
 */
@Repository
public interface WalletRepository extends JpaRepository<Wallet, UUID> {

    Optional<Wallet> findByUserId(UUID userId);

    Optional<Wallet> findByGroupId(UUID groupId);
}
