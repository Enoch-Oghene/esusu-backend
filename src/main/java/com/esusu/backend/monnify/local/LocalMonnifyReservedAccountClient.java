package com.esusu.backend.monnify.local;

import com.esusu.backend.monnify.MonnifyReservedAccountClient;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("local")
public class LocalMonnifyReservedAccountClient extends MonnifyReservedAccountClient {

    private static final Logger log = LoggerFactory.getLogger(LocalMonnifyReservedAccountClient.class);

    /** Moniepoint MFB code — the default Monnify provisions on reserve-account calls. */
    static final String LOCAL_BANK_CODE = "50515";
    static final String LOCAL_BANK_NAME = "Moniepoint MFB (Local Stub)";

    public LocalMonnifyReservedAccountClient() {
        super(null, null);
        log.info("[LocalMonnifyStub] reserved account client active");
    }

    @Override
    public ReserveAccountEnvelope reserve(String accountReference,
                                          String accountName,
                                          String customerEmail,
                                          String customerName) {
        // 10-digit NUBAN in the 900xxxxxxx range to keep it obviously fake.
        long nuban = 9_000_000_000L + ThreadLocalRandom.current().nextLong(0, 100_000_000L);
        String accountNumber = String.valueOf(nuban);
        String reservationRef = "LOCAL-RSV-" + UUID.randomUUID();

        log.info("[LocalMonnifyStub] reserve accountReference={} -> {} at {} (reservation={})",
                accountReference, accountNumber, LOCAL_BANK_CODE, reservationRef);

        ReserveAccountEnvelope.ReserveAccountBody.BankAccount fakeAccount =
                new ReserveAccountEnvelope.ReserveAccountBody.BankAccount(
                        LOCAL_BANK_CODE, LOCAL_BANK_NAME, accountNumber);

        ReserveAccountEnvelope.ReserveAccountBody body =
                new ReserveAccountEnvelope.ReserveAccountBody(
                        "LOCAL_CONTRACT",
                        accountReference,
                        accountName,
                        customerEmail,
                        customerName,
                        "NGN",
                        "ACTIVE",
                        reservationRef,
                        List.of(fakeAccount)
                );
        return new ReserveAccountEnvelope(true, "success", "0", body);
    }
}
