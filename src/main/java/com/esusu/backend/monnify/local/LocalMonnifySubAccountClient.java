package com.esusu.backend.monnify.local;

import com.esusu.backend.monnify.MonnifySubAccountClient;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Local stub for the SubAccount client. Since sub-accounts require
 * merchant activation on real Monnify (email {@code integrations@monnify.com}),
 * the stub is what makes the P7 demo runnable end-to-end locally.
 */
@Component
@Profile("local")
public class LocalMonnifySubAccountClient extends MonnifySubAccountClient {

    private static final Logger log = LoggerFactory.getLogger(LocalMonnifySubAccountClient.class);

    static final String FAKE_CODE_PREFIX = "MFY_SUB_LOCAL_";

    public LocalMonnifySubAccountClient() {
        super(null, null);
        log.info("[LocalMonnifyStub] subaccount client active");
    }

    @Override
    public SubAccountListEnvelope create(String bankCode,
                                         String accountNumber,
                                         String email,
                                         BigDecimal defaultSplitPercentage) {
        String code = FAKE_CODE_PREFIX + UUID.randomUUID().toString().substring(0, 12);
        SubAccountBody body = new SubAccountBody(
                code,
                "Local Stub Account",
                accountNumber,
                bankCode,
                "Local Bank",
                "NGN",
                email,
                defaultSplitPercentage
        );
        log.info("[LocalMonnifyStub] create sub-account -> {}", code);
        return new SubAccountListEnvelope(true, "success", "0", List.of(body));
    }

    @Override
    public SubAccountListEnvelope list() {
        return new SubAccountListEnvelope(true, "success", "0", List.of());
    }

    @Override
    public SubAccountEnvelope update(String subAccountCode,
                                     String bankCode,
                                     String accountNumber,
                                     String email,
                                     BigDecimal defaultSplitPercentage) {
        SubAccountBody body = new SubAccountBody(
                subAccountCode,
                "Local Stub Account (updated)",
                accountNumber,
                bankCode,
                "Local Bank",
                "NGN",
                email,
                defaultSplitPercentage
        );
        log.info("[LocalMonnifyStub] update sub-account {}", subAccountCode);
        return new SubAccountEnvelope(true, "success", "0", body);
    }

    @Override
    public SubAccountEnvelope delete(String subAccountCode) {
        log.info("[LocalMonnifyStub] delete sub-account {}", subAccountCode);
        SubAccountBody body = new SubAccountBody(
                subAccountCode, null, null, null, null, "NGN", null, null
        );
        return new SubAccountEnvelope(true, "success", "0", body);
    }
}
