package com.dossier.api.security;

import java.util.Arrays;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.oauth2.core.ClaimAccessor;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Utility class for Spring Security.
 */
public final class SecurityUtils {

    public static final MacAlgorithm JWT_ALGORITHM = MacAlgorithm.HS512;

    public static final String AUTHORITIES_CLAIM = "auth";

    public static final String USER_ID_CLAIM = "userId";
    /** Present (true) on the tokens of an account that must change an administrator-issued temporary password before doing anything else. */
    public static final String PASSWORD_CHANGE_CLAIM = "pcr";

    // Distinguishes a short-lived access token from a long-lived refresh token.
    // A refresh token must never be accepted as an access token (enforced by the
    // strict resource-server decoder in SecurityJwtConfiguration).
    public static final String TOKEN_TYPE_CLAIM = "token_type";

    // Enterprise V2 (X1.5): a session minted on a tenant host is bound to that tenant. tid = organization id, hid = the
    // hostname row it was minted on. Personal tokens have neither; enterprise extension tokens carry tid without hid.
    public static final String TENANT_CLAIM = "tid";

    public static final String HOSTNAME_CLAIM = "hid";

    /**
     * Decision O4 (docs/enterprise-v2/19 sections 6.2 and 6.3): {@code ext=1} marks an ENTERPRISE account's token minted for the browser extension.
     * It carries {@code tid} too, is accepted on the platform host (the extension calls api.kiwiply.com) and only reaches {@code ExtensionRoutes}.
     * A personal extension token has no such claim and keeps today's route set.
     */
    public static final String EXTENSION_CLAIM = "ext";

    /** Whether an {@code ext} claim value marks an extension token. */
    public static boolean isExtension(Object claim) {
        return claim instanceof Number n ? n.intValue() == 1 : Boolean.TRUE.equals(claim);
    }

    public static final String ACCESS_TOKEN_TYPE = "access";

    public static final String REFRESH_TOKEN_TYPE = "refresh";

    private SecurityUtils() {}

    /**
     * Get the login of the current user.
     *
     * @return the login of the current user.
     */
    public static Optional<String> getCurrentUserLogin() {
        SecurityContext securityContext = SecurityContextHolder.getContext();
        return Optional.ofNullable(extractPrincipal(securityContext.getAuthentication()));
    }

    private static String extractPrincipal(Authentication authentication) {
        if (authentication == null) {
            return null;
        } else if (authentication.getPrincipal() instanceof UserDetails springSecurityUser) {
            return springSecurityUser.getUsername();
        } else if (authentication.getPrincipal() instanceof Jwt jwt) {
            return jwt.getSubject();
        } else if (authentication.getPrincipal() instanceof String s) {
            return s;
        }
        return null;
    }

    /**
     * Get the JWT of the current user.
     *
     * @return the JWT of the current user.
     */
    public static Optional<String> getCurrentUserJWT() {
        SecurityContext securityContext = SecurityContextHolder.getContext();
        return Optional.ofNullable(securityContext.getAuthentication())
            .filter(authentication -> authentication.getCredentials() instanceof String)
            .map(authentication -> (String) authentication.getCredentials());
    }

    /**
     * Get the Id of the current user.
     *
     * @return the Id of the current user.
     */
    public static Optional<Long> getCurrentUserId() {
        SecurityContext securityContext = SecurityContextHolder.getContext();
        return Optional.ofNullable(securityContext.getAuthentication())
            .filter(authentication -> authentication.getPrincipal() instanceof ClaimAccessor)
            .map(authentication -> (ClaimAccessor) authentication.getPrincipal())
            .map(principal -> principal.getClaim(USER_ID_CLAIM));
    }

    /**
     * The organization ({@code tid}) of the current request's EXTENSION token ({@code ext=1}), or empty for every other token (a personal extension
     * session, a web session, no JWT). Only a session minted by the connect-code exchange carries both claims.
     */
    public static Optional<Long> currentExtensionTenant() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof ClaimAccessor claims)) return Optional.empty();
        if (!isExtension(claims.getClaim(EXTENSION_CLAIM))) return Optional.empty();
        return claims.getClaim(TENANT_CLAIM) instanceof Number n ? Optional.of(n.longValue()) : Optional.empty();
    }

    /**
     * The organization the current token is bound to ({@code tid}), when it is: a session minted on a tenant host, or an enterprise extension token.
     *
     * @return the organization id of the current tenant-bound token, else empty.
     */
    public static Optional<Long> getCurrentTenantId() {
        SecurityContext securityContext = SecurityContextHolder.getContext();
        return Optional.ofNullable(securityContext.getAuthentication())
            .filter(authentication -> authentication.getPrincipal() instanceof ClaimAccessor)
            .map(authentication -> (ClaimAccessor) authentication.getPrincipal())
            .map(principal -> principal.getClaim(TENANT_CLAIM))
            .map(v -> v instanceof Number n ? n.longValue() : v instanceof String s && !s.isBlank() ? Long.valueOf(s) : null);
    }

    /**
     * Check if a user is authenticated.
     *
     * @return true if the user is authenticated, false otherwise.
     */
    public static boolean isAuthenticated() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && getAuthorities(authentication).noneMatch(AuthoritiesConstants.ANONYMOUS::equals);
    }

    /**
     * Checks if the current user has any of the authorities.
     *
     * @param authorities the authorities to check.
     * @return true if the current user has any of the authorities, false otherwise.
     */
    public static boolean hasCurrentUserAnyOfAuthorities(String... authorities) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return (
            authentication != null && getAuthorities(authentication).anyMatch(authority -> Arrays.asList(authorities).contains(authority))
        );
    }

    /**
     * Checks if the current user has none of the authorities.
     *
     * @param authorities the authorities to check.
     * @return true if the current user has none of the authorities, false otherwise.
     */
    public static boolean hasCurrentUserNoneOfAuthorities(String... authorities) {
        return !hasCurrentUserAnyOfAuthorities(authorities);
    }

    /**
     * Checks if the current user has a specific authority.
     *
     * @param authority the authority to check.
     * @return true if the current user has the authority, false otherwise.
     */
    public static boolean hasCurrentUserThisAuthority(String authority) {
        return hasCurrentUserAnyOfAuthorities(authority);
    }

    private static Stream<String> getAuthorities(Authentication authentication) {
        return authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority);
    }
}
