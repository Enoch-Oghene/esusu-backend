package com.esusu.backend.auth.otp;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;


@Component
@Profile({"local", "sandbox"})
public class LoggingSmsProvider implements SmsProvider {

    private static final Logger log = LoggerFactory.getLogger(LoggingSmsProvider.class);

    @Override
    public void send(String phone, String message) {
        log.info("*** DEV SMS *** to {}: {}", phone, message);
    }

    @Override
    public String name() {
        return "logging-dev";
    }
}
