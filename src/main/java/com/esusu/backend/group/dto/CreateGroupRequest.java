package com.esusu.backend.group.dto;

import com.esusu.backend.group.GroupFrequency;
import com.esusu.backend.group.GroupType;
import com.esusu.backend.group.GroupVisibility;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;


public record CreateGroupRequest(

        @NotBlank
        @Size(min = 3, max = 255, message = "name must be 3-255 characters")
        String name,

        @NotNull
        GroupType type,

        @NotNull
        @DecimalMin(value = "1.00", message = "contributionAmount must be at least 1.00 NGN")
        BigDecimal contributionAmount,

        @NotNull
        GroupFrequency frequency,

        @NotNull
        LocalDate cycleStartDate,

        @NotNull
        GroupVisibility visibility,

        /** Optional — null means no trust score requirement. */
        Integer minTrustScore,

        boolean allowsInternationalContributions,

        /** Required for TARGET type, must be null for ROTATING. Service checks. */
        BigDecimal targetAmount,

        /** Required for TARGET type, must be null for ROTATING. Service checks. */
        LocalDate targetDate
) {
}
