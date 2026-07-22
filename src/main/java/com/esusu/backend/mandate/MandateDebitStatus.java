package com.esusu.backend.mandate;

/** Lifecycle of an individual debit call against a mandate. */
public enum MandateDebitStatus {
    /** Debit has been submitted; Monnify hasn't returned a terminal outcome yet. */
    PENDING,
    SUCCESS,
    FAILED
}
