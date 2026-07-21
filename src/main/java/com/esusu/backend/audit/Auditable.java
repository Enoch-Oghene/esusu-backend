package com.esusu.backend.audit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;


@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Auditable {

    /** Free-form action name, e.g. {@code "PAYOUT_EXECUTE"}, {@code "LOAN_DISBURSE"}. */
    String action();

    String entityType();
}
