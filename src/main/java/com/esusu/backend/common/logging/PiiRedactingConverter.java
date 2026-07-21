package com.esusu.backend.common.logging;

import ch.qos.logback.classic.pattern.ClassicConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;


public class PiiRedactingConverter extends ClassicConverter {

    @Override
    public String convert(ILoggingEvent event) {
        return PiiRedactor.redact(event.getFormattedMessage());
    }
}
