package com.rayler.license.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LicenseTokenRequest(
        @JsonProperty("jwt") @NotBlank String jwt,
        @JsonProperty("hwid") @NotBlank @Size(min = 16, max = 128) String hwid
) { }
