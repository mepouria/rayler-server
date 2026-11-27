package com.rayler.license.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record TrialStatusResponse(
        @JsonProperty("available") boolean available,
        @JsonProperty("reason") String reason,
        @JsonProperty("product_id") String productId,
        @JsonProperty("claimed_at") String claimedAt,
        @JsonProperty("expires_at") String expiresAt
) { }
