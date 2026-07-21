package com.esusu.backend.user;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * JPA repository for {@link BankAccount}. Populated via Name Enquiry
 * during KYC — the account holder's name is resolved from bank code +
 * account number BEFORE the row lands here.
 */
@Repository
public interface BankAccountRepository extends JpaRepository<BankAccount, UUID> {

    List<BankAccount> findByUserId(UUID userId);

    Optional<BankAccount> findByUserIdAndBankCodeAndAccountNumber(
            UUID userId, String bankCode, String accountNumber);
}
