package com.rayler.license.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record SetLicenseSeatLimitRequest(
        @JsonProperty("new_limit") @Min(1) @Max(100) int newLimit
) { }
