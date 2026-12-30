package com.bankledger.platform;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Tells the rest of the service who is making the request, using the checked token. */
@Component
public class CurrentUser {

    /**
     * The caller's user ID. Refuses the request if nobody is logged in or the role is wrong.
     * It is one call on purpose, so no endpoint can use the ID and forget the role.
     */
    public String requireRole(Role role) {
        var user = loggedIn();
        if (!has(user, role)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "This needs the role " + role + ".");
        }
        return user.getName();
    }

    /** For reading: customers, who see their own data, and admins, who see everyone's. */
    public Viewer requireCustomerOrAdmin() {
        var user = loggedIn();
        boolean admin = has(user, Role.ADMIN);
        if (!admin && !has(user, Role.CUSTOMER)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "This needs the role CUSTOMER or ADMIN.");
        }
        return new Viewer(user.getName(), admin);
    }

    private static Authentication loggedIn() {
        var user = SecurityContextHolder.getContext().getAuthentication();
        if (user == null || user.getName() == null || user.getName().isBlank()) {
            throw new ApiException(ErrorCode.UNAUTHENTICATED, "Send a valid login token.");
        }
        return user;
    }

    private static boolean has(Authentication user, Role role) {
        return user.getAuthorities().contains(new SimpleGrantedAuthority(role.name()));
    }
}
