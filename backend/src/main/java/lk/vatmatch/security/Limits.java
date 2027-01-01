package lk.vatmatch.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The limits of docs/design.md "Accounts and sign-in". Each is a setting below vatmatch.limits. The
 * times of the windows are fixed, and stand in {@link AttemptCounts.Kind}.
 */
@ConfigurationProperties("vatmatch.limits")
record Limits(
    @DefaultValue("5") int wrongPasswordsPerAddressAndNetwork,
    @DefaultValue("30") int wrongPasswordsPerNetwork,
    @DefaultValue("120") int signInsPerNetwork,
    @DefaultValue("30") int wrongCodesPerAccount,
    @DefaultValue("10") int codesPerAccount) {}
