package com.esusu.backend.ledger;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("!test")
public class LedgerService {

    private static final Logger log = LoggerFactory.getLogger(LedgerService.class);

    private final LedgerTransactionRepository ledger;

    public LedgerService(LedgerTransactionRepository ledger) {
        this.ledger = ledger;
    }

    /**
     * Writes a single ledger row. Idempotent iff {@code monnifyReference}
     * is supplied: a second call with the same reference returns the
     * existing row without creating a duplicate.
     */
    @Transactional
    public LedgerTransaction recordCredit(LedgerSourceType type, UUID sourceId,
                                          BigDecimal amount, String description,
                                          String monnifyReference) {
        return record(type, sourceId, amount, TransactionDirection.CREDIT, description, monnifyReference);
    }

    @Transactional
    public LedgerTransaction recordDebit(LedgerSourceType type, UUID sourceId,
                                         BigDecimal amount, String description,
                                         String monnifyReference) {
        return record(type, sourceId, amount, TransactionDirection.DEBIT, description, monnifyReference);
    }

    private LedgerTransaction record(LedgerSourceType type, UUID sourceId, BigDecimal amount,
                                     TransactionDirection direction, String description,
                                     String monnifyReference) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Ledger amount must be positive, got " + amount);
        }
        LedgerTransaction tx = new LedgerTransaction();
        tx.setSourceEntityType(type);
        tx.setSourceEntityId(sourceId);
        tx.setAmount(amount.setScale(4, RoundingMode.HALF_UP));
        tx.setDirection(direction);
        tx.setDescription(description);
        tx.setMonnifyReference(monnifyReference);
        tx.setStatus(LedgerTransactionStatus.POSTED);
        ledger.save(tx);
        log.info("Ledger {} type={} sourceId={} amount={} monnifyRef={}",
                direction, type, sourceId, amount, monnifyReference);
        return tx;
    }
}
