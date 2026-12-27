package com.bankledger.platform;

/** Tells the rest of the service who is making the request. */
public interface CurrentUser {

    /**
     * The caller's user ID. Refuses the request if nobody is logged in or the role is wrong.
     * It is one call on purpose, so no endpoint can use the ID and forget the role.
     */
    String requireRole(Role role);
}
