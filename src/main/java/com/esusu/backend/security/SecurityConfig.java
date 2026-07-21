package com.esusu.backend.security;

import com.esusu.backend.security.ratelimit.AuthRateLimitFilter;
import com.esusu.backend.security.ratelimit.WebhookRateLimitFilter;
import com.esusu.backend.webhook.MonnifyIpAllowlistFilter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.XXssProtectionHeaderWriter;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;

/**
 * Root Spring Security configuration.
 *
 * <p><b>Phase 11.1 fixes on top of the initial Phase 11 build:</b>
 * <ul>
 *   <li>Rate-limit filters and the Monnify IP allowlist filter are now
 *       wired directly into Spring Security's filter chain via
 *       {@code .addFilterBefore(...)}, replacing the earlier reliance on
 *       {@code @Component + @Order} auto-registration. Spring Boot's
 *       filter auto-registration doesn't always honour {@code @Order}
 *       relative to {@code OncePerRequestFilter} beans, so the filters
 *       weren't reliably running before Spring Security in the previous
 *       shape. Injecting them here and adding them explicitly makes the
 *       chain deterministic. {@link ObjectProvider} lets them be
 *       optional (the local profile doesn't create them, and the app
 *       currently doesn't boot in local for unrelated reasons anyway).</li>
 *   <li>To prevent double-registration (once by the servlet container's
 *       auto-config, once here), each of the three filter beans is also
 *       exposed via a {@link FilterRegistrationBean} that sets
 *       {@code enabled=false} — that's the Spring Boot 3 canonical way
 *       to opt a bean OUT of automatic servlet registration when it
 *       will be added elsewhere.</li>
 *   <li>HSTS now uses {@link AnyRequestMatcher} so the header fires on
 *       every response, not only HTTPS ones. Behind a TLS-terminating
 *       load balancer the app sees HTTP requests, so restricting HSTS
 *       to HTTPS-only means the LB clients never receive the header.
 *       Overriding the matcher to "any request" makes HSTS work
 *       correctly in that topology and also lets the smoke test
 *       observe the header over plain HTTP.</li>
 * </ul>
 */
@Configuration
@EnableMethodSecurity
@Profile("!test")
public class SecurityConfig {

    /** Endpoints reachable without an access token. */
    private static final String[] PUBLIC_PATHS = {
            "/actuator/health",
            "/actuator/info",
            "/api/v1/health/**",
            "/api/v1/auth/signup",
            "/api/v1/auth/verify-otp",
            "/api/v1/auth/login",
            "/api/v1/auth/refresh",
            "/api/v1/auth/resend-otp",
            "/api/v1/auth/verify-device",
            "/api/v1/diagnostics/monnify-auth",
            "/api/v1/webhooks/monnify",
            "/swagger-ui/**",
            "/v3/api-docs/**"
    };

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtAuthenticationFilter jwtFilter,
            ObjectProvider<MonnifyIpAllowlistFilter> ipFilterProvider,
            ObjectProvider<WebhookRateLimitFilter> webhookRlProvider,
            ObjectProvider<AuthRateLimitFilter> authRlProvider) throws Exception {

        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(PUBLIC_PATHS).permitAll()
                        .anyRequest().authenticated()
                )
                .exceptionHandling(eh -> eh
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
                )
                .headers(h -> h
                        .contentTypeOptions(HeadersConfigurer.ContentTypeOptionsConfig::and)
                        .frameOptions(HeadersConfigurer.FrameOptionsConfig::deny)
                        .referrerPolicy(rp -> rp.policy(
                                ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        // Force HSTS on every request, not just HTTPS. Behind a
                        // TLS-terminating LB the app receives HTTP and would
                        // otherwise never emit the header. See class Javadoc.
                        .httpStrictTransportSecurity(hsts -> hsts
                                .requestMatcher(AnyRequestMatcher.INSTANCE)
                                .includeSubDomains(true)
                                .maxAgeInSeconds(31_536_000L))
                        .xssProtection(x -> x.headerValue(
                                XXssProtectionHeaderWriter.HeaderValue.ENABLED_MODE_BLOCK))
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'self'; "
                                        + "img-src 'self' data:; "
                                        + "style-src 'self' 'unsafe-inline'; "
                                        + "script-src 'self'; "
                                        + "connect-src 'self'; "
                                        + "frame-ancestors 'none'"))
                );

        // Phase 11.1: wire our custom filters into the security chain
        // explicitly, in the desired order:
        //
        //   ipFilter  -> webhookRl -> authRl -> jwtFilter -> ...
        //
        // Each is optional via ObjectProvider so profile skew (e.g. local
        // missing sandbox-only beans) doesn't fail bean construction.
        MonnifyIpAllowlistFilter ipFilter = ipFilterProvider.getIfAvailable();
        WebhookRateLimitFilter webhookRl = webhookRlProvider.getIfAvailable();
        AuthRateLimitFilter authRl = authRlProvider.getIfAvailable();

        http.addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
        if (authRl != null) {
            http.addFilterBefore(authRl, JwtAuthenticationFilter.class);
        }
        if (webhookRl != null) {
            http.addFilterBefore(webhookRl, JwtAuthenticationFilter.class);
        }
        if (ipFilter != null) {
            http.addFilterBefore(ipFilter, JwtAuthenticationFilter.class);
        }

        return http.build();
    }

    // ------------------------------------------------------------------
    // Disable Spring Boot's automatic servlet registration for the
    // filters we just added to the security chain. Without these beans,
    // Spring Boot would ALSO auto-register each @Component filter as a
    // servlet filter with URL pattern "/*" — double-registration means
    // the filter runs twice per request AND at a different order than
    // intended. FilterRegistrationBean with setEnabled(false) is the
    // canonical opt-out.
    //
    // Each is gated by @ConditionalOnBean so the registration is only
    // created when the underlying filter itself exists. In the local
    // profile those filters aren't beans (they're @Profile("sandbox",
    // "live")) — creating a FilterRegistrationBean with a null filter
    // would crash Tomcat at startup because AbstractFilterRegistrationBean
    // asserts filter != null in getDescription(). Fixed in Phase 12
    // after that exact failure showed up in local dev.
    // ------------------------------------------------------------------

    @Bean
    @ConditionalOnBean(MonnifyIpAllowlistFilter.class)
    public FilterRegistrationBean<MonnifyIpAllowlistFilter> disableIpAllowlistAutoRegistration(
            MonnifyIpAllowlistFilter filter) {
        FilterRegistrationBean<MonnifyIpAllowlistFilter> reg = new FilterRegistrationBean<>(filter);
        reg.setEnabled(false);
        return reg;
    }

    @Bean
    @ConditionalOnBean(WebhookRateLimitFilter.class)
    public FilterRegistrationBean<WebhookRateLimitFilter> disableWebhookRateLimitAutoRegistration(
            WebhookRateLimitFilter filter) {
        FilterRegistrationBean<WebhookRateLimitFilter> reg = new FilterRegistrationBean<>(filter);
        reg.setEnabled(false);
        return reg;
    }

    @Bean
    @ConditionalOnBean(AuthRateLimitFilter.class)
    public FilterRegistrationBean<AuthRateLimitFilter> disableAuthRateLimitAutoRegistration(
            AuthRateLimitFilter filter) {
        FilterRegistrationBean<AuthRateLimitFilter> reg = new FilterRegistrationBean<>(filter);
        reg.setEnabled(false);
        return reg;
    }

    /**
     * BCrypt with default strength 10. Adequate for password hashing at
     * current login volumes.
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
