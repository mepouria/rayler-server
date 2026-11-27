package com.rayler.license.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Invite payload accepts any account identifier: username, phone or email.
 * Legacy clients keep sending {"email": ...} and remain fully supported.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record InviteLicenseMemberRequest(
        @JsonProperty("identifier") String identifier,
        @JsonProperty("email") String email,
        @JsonProperty("phone") String phone,
        @JsonProperty("username") String username
) {
    /** Returns the first non-blank identifier; null when every field is empty. */
    public String resolveIdentifier() {
        if (identifier != null && !identifier.isBlank()) return identifier.trim();
        if (username != null && !username.isBlank()) return username.trim();
        if (email != null && !email.isBlank()) return email.trim();
        if (phone != null && !phone.isBlank()) return phone.trim();
        return null;
    }
}
