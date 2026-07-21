package com.esusu.backend.kyc.dto;

public record NameEnquiryResponse(
        String accountNumber,
        String accountName,
        String bankCode
) {
}
