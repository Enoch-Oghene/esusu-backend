package com.esusu.backend.security;

import com.esusu.backend.auth.jwt.JwtService;
import com.esusu.backend.auth.jwt.JwtValidationException;
import com.esusu.backend.auth.jwt.TokenType;
import com.esusu.backend.user.Role;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Extracts the JWT from the {@code Authorization: Bearer <token>} header,
 * validates it via {@link JwtService}, and populates Spring Security's
 * context with an {@link AuthenticatedUser} principal.
 *
 * <p>Missing or invalid tokens do NOT throw here — the filter simply
 * leaves the context empty and lets Spring Security's downstream
 * authorization rules decide (public endpoints proceed; protected ones
 * return 401 via the default entry point).
 *
 * <p>Authorities granted:
 * <ul>
 *   <li>{@code ROLE_USER} — every authenticated caller.</li>
 *   <li>{@code KYC_TIER_0..N} for every tier up to and including the
 *       user's — so {@code hasAuthority('KYC_TIER_2')} correctly permits
 *       a Tier 3 user.</li>
 *   <li>{@code ROLE_ADMIN} — Phase 11. Only if the JWT's {@code role}
 *       claim is {@link Role#ADMIN}. Makes {@code hasRole('ADMIN')} and
 *       {@code hasAuthority('ROLE_ADMIN')} work in {@code @PreAuthorize}.</li>
 * </ul>
 */
@Component
@Profile("!test")
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;

    public JwtAuthenticationFilter(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {

        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            chain.doFilter(request, response);
            return;
        }

        String token = header.substring(BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            chain.doFilter(request, response);
            return;
        }

        try {
            JwtService.ParsedToken parsed = jwtService.parse(token, TokenType.ACCESS);

            AuthenticatedUser principal = new AuthenticatedUser(
                    parsed.userId(), parsed.phone(), parsed.kycTier(), parsed.role());

            List<SimpleGrantedAuthority> authorities =
                    grantAuthorities(parsed.kycTier().ordinal(), parsed.role());

            UsernamePasswordAuthenticationToken auth =
                    new UsernamePasswordAuthenticationToken(principal, null, authorities);
            auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

            SecurityContextHolder.getContext().setAuthentication(auth);

        } catch (JwtValidationException e) {
            log.debug("JWT rejected: {}", e.getMessage());
            SecurityContextHolder.clearContext();
        }

        chain.doFilter(request, response);
    }

    private static List<SimpleGrantedAuthority> grantAuthorities(int upToTierOrdinal, Role role) {
        List<SimpleGrantedAuthority> out = new ArrayList<>(upToTierOrdinal + 3);
        out.add(new SimpleGrantedAuthority("ROLE_USER"));
        for (int i = 0; i <= upToTierOrdinal; i++) {
            out.add(new SimpleGrantedAuthority("KYC_TIER_" + i));
        }
        if (role == Role.ADMIN) {
            out.add(new SimpleGrantedAuthority("ROLE_ADMIN"));
        }
        return out;
    }
}
