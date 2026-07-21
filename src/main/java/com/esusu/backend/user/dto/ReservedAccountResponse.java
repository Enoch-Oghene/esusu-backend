package com.esusu.backend.user.dto;

import com.esusu.backend.user.AccountType;
import com.esusu.backend.user.ReservedAccountStatus;
import java.util.UUID;

/**
 * The virtual account details a client renders as "transfer to this
 * account to contribute." Deliberately excludes internal identifiers
 * (Monnify reference, our own id) that the customer doesn't need to
 * see — those still exist on the entity for reconciliation.
 */
public record ReservedAccountResponse(
        UUID id,
        String accountNumber,
        String accountName,
        String bankName,
        AccountType accountType,
        ReservedAccountStatus status
) {
}
