package com.applypilot.security;

public final class AuthContext {

    private static final ThreadLocal<AuthService.TokenClaims> CURRENT = new ThreadLocal<>();

    private AuthContext() {}

    public static void set(AuthService.TokenClaims claims) {
        CURRENT.set(claims);
    }

    public static AuthService.TokenClaims get() {
        return CURRENT.get();
    }

    public static Long requireUserId() {
        AuthService.TokenClaims claims = CURRENT.get();
        if (claims == null || claims.userId() == null) {
            throw new SecurityException("Authentication required");
        }
        return claims.userId();
    }

    public static void clear() {
        CURRENT.remove();
    }
}
