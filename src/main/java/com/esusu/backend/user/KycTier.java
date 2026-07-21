package com.esusu.backend.user;

/**
 * KYC tier gating feature access, per §4 of the build spec.
 *
 * <ul>
 *   <li>{@link #TIER_0}: phone only — can browse public groups, cannot join or contribute</li>
 *   <li>{@link #TIER_1}: BVN verified — can join groups, contribute up to low caps</li>
 *   <li>{@link #TIER_2}: BVN + Name match — higher caps, can create groups</li>
 *   <li>{@link #TIER_3}: NIN verified — unlocks loans and high-value groups</li>
 * </ul>
 */
public enum KycTier {
    TIER_0,
    TIER_1,
    TIER_2,
    TIER_3
}
