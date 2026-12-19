package com.danielagapov.spawn.shared.util;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

/**
 * Tells whether the current request was made by an administrator: the account named by ADMIN_USERNAME
 * (the one the getspawn.com/admin portal signs in as, and App Review uses), or anyone with ROLE_ADMIN.
 * Regular users are ROLE_ACTIVE, so endpoints that expose everyone's data (all feedback, with emails)
 * must check this instead of relying on the URL being unlisted.
 */
@Component
public class AdminAccessChecker {
    private final String adminUsername;

    public AdminAccessChecker(@Value("${ADMIN_USERNAME:}") String adminUsername) {
        this.adminUsername = adminUsername == null ? "" : adminUsername.trim();
    }

    public boolean isAdmin() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof UserDetails userDetails)) {
            return false;
        }
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            if ("ROLE_ADMIN".equals(authority.getAuthority())) return true;
        }
        return !adminUsername.isEmpty() && adminUsername.equals(userDetails.getUsername());
    }
}
