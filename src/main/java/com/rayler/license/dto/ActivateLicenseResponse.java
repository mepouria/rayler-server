package com.rayler.license.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

public record ActivateLicenseResponse(
        @JsonProperty("jwt") String jwt,
        @JsonProperty("expires_at") String expiresAt,
        @JsonProperty("product_id") String productId,
        @JsonProperty("features") List<String> features,
        @JsonProperty("device_id") String deviceId,
        @JsonProperty("seat_used") int seatUsed,
        @JsonProperty("seat_limit") int seatLimit
) { }
