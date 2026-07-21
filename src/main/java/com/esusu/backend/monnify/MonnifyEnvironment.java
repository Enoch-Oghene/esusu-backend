package com.esusu.backend.monnify;

/**
 * Which Monnify environment the app is pointed at.
 *
 * <p>Bound from {@code monnify.environment} in the active profile config.
 * Distinct from Spring's own profile name because the same profile might
 * conceivably point at sandbox during a staging drill; the value here is
 * the operational truth used by error messages, alerts, and any
 * environment-specific branching (e.g. the D06 IP-whitelist warning in
 * §6, which is a LIVE-only condition).
 */
public enum MonnifyEnvironment {
    SANDBOX,
    LIVE
}
