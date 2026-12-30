package com.techsophy.tsf.commons.internal;

import java.net.URI;

/** Checks configured base URLs. Internal to this library, not part of its public API. */
public final class BaseUrls {

    private BaseUrls() {
    }

    /**
     * Requires a plain http(s) URL and removes trailing slashes.
     *
     * @param value the configured URL
     * @param name  name to use in the error message
     * @return the URL without trailing slashes
     * @throws IllegalArgumentException if the URL is blank, malformed, or has user info, a query or a fragment; the
     *                                  message does not repeat the value, which could hold credentials
     */
    public static String require(String value, String name) {
        String trimmed = value == null ? "" : value.replaceFirst("/+$", "");
        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(name + " is not a valid URL");
        }
        boolean http = "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
        if (!http || uri.getHost() == null || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException(
                    name + " must be an http(s) URL without user info, query or fragment");
        }
        return trimmed;
    }
}
