package com.dossier.api.security;

/**
 * Constants for Spring Security authorities.
 */
public final class AuthoritiesConstants {

    public static final String ADMIN = "ROLE_ADMIN";

    /** Platform support access is deliberately separate from the broad admin role (Enterprise V2 X6.17). */
    public static final String SUPPORT_ACCESS = "support.access";

    public static final String USER = "ROLE_USER";

    public static final String ANONYMOUS = "ROLE_ANONYMOUS";

    private AuthoritiesConstants() {}
}
