package com.rayler.license.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Map;

public record LicenseInfoResponse(
        @JsonProperty("license") Map<String, Object> license,
        @JsonProperty("user") Map<String, Object> user,
        @JsonProperty("sessions") List<SessionInfo> sessions,
        @JsonProperty("current_device_id") String currentDeviceId
) {
    public record SessionInfo(
            @JsonProperty("id") String id,
            @JsonProperty("device_id") String deviceId,
            @JsonProperty("is_current") boolean current,
            @JsonProperty("machine_name") String machineName,
            @JsonProperty("os_version") String osVersion,
            @JsonProperty("client_version") String clientVersion,
            @JsonProperty("status") String status,
            @JsonProperty("activated_at") String activatedAt,
            @JsonProperty("last_seen_at") String lastSeenAt
    ) { }
}
