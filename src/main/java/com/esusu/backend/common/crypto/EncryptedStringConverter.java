package com.esusu.backend.common.crypto;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

@Component
@Converter(autoApply = false)
@org.springframework.context.annotation.Profile("!test")
@Scope(ConfigurableBeanFactory.SCOPE_SINGLETON)
public class EncryptedStringConverter implements AttributeConverter<String, String> {

    /**
     * Statically-held pointer set by the Spring-managed constructor so
     * JPA can instantiate this converter reflectively (as it does when
     * Hibernate boots) and still find the injected {@link CryptoService}.
     * Same pattern the Spring docs recommend for {@code @Converter}
     * beans that need dependencies.
     */
    private static CryptoService crypto;

    @Autowired
    public EncryptedStringConverter(CryptoService cryptoService) {
        EncryptedStringConverter.crypto = cryptoService;
    }

    /** Required no-arg for Hibernate's reflective instantiation. */
    public EncryptedStringConverter() {
        // no-op — the Spring bean created via the other ctor sets the static.
    }

    @Override
    public String convertToDatabaseColumn(String attribute) {
        return crypto == null ? attribute : crypto.encrypt(attribute);
    }

    @Override
    public String convertToEntityAttribute(String dbData) {
        return crypto == null ? dbData : crypto.decrypt(dbData);
    }
}
