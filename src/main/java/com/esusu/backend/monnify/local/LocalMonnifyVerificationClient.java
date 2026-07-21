package com.esusu.backend.monnify.local;

import com.esusu.backend.kyc.MonnifyVerificationClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;


@Component
@Profile("local")
public class LocalMonnifyVerificationClient extends MonnifyVerificationClient {

    private static final Logger log = LoggerFactory.getLogger(LocalMonnifyVerificationClient.class);

    public LocalMonnifyVerificationClient() {
        super(null);
        log.info("[LocalMonnifyStub] verification client active (currently unused under local — kept for symmetry)");
    }

    @Override
    public NameEnquiryEnvelope nameEnquiry(String accountNumber, String bankCode) {
        log.info("[LocalMonnifyStub] nameEnquiry account={} bank={}", accountNumber, bankCode);
        return new NameEnquiryEnvelope(
                true, "success", "0",
                new NameEnquiryEnvelope.NameEnquiryBody(accountNumber, "Local Stub Account Holder", bankCode)
        );
    }

    @Override
    public BvnAccountMatchEnvelope bvnAccountMatch(String bvn, String accountNumber, String bankCode) {
        log.info("[LocalMonnifyStub] bvnAccountMatch account={} bank={}", accountNumber, bankCode);
        return new BvnAccountMatchEnvelope(
                true, "success", "0",
                new BvnAccountMatchEnvelope.BvnAccountMatchBody(
                        bvn, accountNumber, "Local Stub Account Holder", "MATCHED")
        );
    }

    @Override
    public BvnDetailsMatchEnvelope bvnDetailsMatch(String bvn, String firstName, String lastName, String dob) {
        log.info("[LocalMonnifyStub] bvnDetailsMatch firstName={} lastName={}", firstName, lastName);
        return new BvnDetailsMatchEnvelope(
                true, "success", "0",
                new BvnDetailsMatchEnvelope.BvnDetailsBody(bvn, "MATCHED")
        );
    }

    @Override
    public NinVerifyEnvelope ninVerify(String nin) {
        // Real client emits a MONNIFY_COST log line here for finance
        // reconciliation. Deliberately omitted in the stub — no cost was
        // actually incurred and a fake cost log would poison invoice
        // reconciliation if it ever leaked out of local.
        log.info("[LocalMonnifyStub] ninVerify (no real call, no cost incurred)");
        return new NinVerifyEnvelope(
                true, "success", "0",
                new NinVerifyEnvelope.NinBody(nin, "Local", "Stub", "1990-01-01")
        );
    }
}
