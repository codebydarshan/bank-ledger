package com.bankledger.platform;

/** Someone who wants to read data. A customer may read their own; an admin may read everyone's. */
public record Viewer(String subject, boolean admin) {
}
