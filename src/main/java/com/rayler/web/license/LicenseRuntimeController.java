package com.rayler.web.license;

import com.rayler.license.LicenseRuntimeService;
import com.rayler.license.dto.*;
import com.rayler.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Public runtime protocol consumed by the launcher. Responses intentionally are not wrapped in BaseResponse. */
@RestController
@RequestMapping("/v1/license")
public class LicenseRuntimeController {

    private final LicenseRuntimeService runtime;
    private final CurrentUser currentUser;

    public LicenseRuntimeController(LicenseRuntimeService runtime, CurrentUser currentUser) {
        this.runtime = runtime;
        this.currentUser = currentUser;
    }

    @PostMapping("/activate")
    public ActivateLicenseResponse activate(@Valid @RequestBody ActivateLicenseRequest request) {
        return runtime.activate(request, currentUser.requireUserId());
    }

    @PostMapping("/heartbeat")
    public HeartbeatResponse heartbeat(@Valid @RequestBody LicenseTokenRequest request) {
        return runtime.heartbeat(request);
    }

    /** Actual product-process liveness ping; independent of launcher license heartbeat. */
    @PostMapping("/presence")
    public Map<String, Object> presence(@Valid @RequestBody ProductPresenceRequest request) {
        return runtime.presence(request);
    }

    @PostMapping("/presence/offline")
    public Map<String, Object> presenceOffline(@Valid @RequestBody ProductPresenceRequest request) {
        return runtime.presenceOffline(request);
    }

    @PostMapping("/deactivate")
    public Map<String, Object> deactivate(@Valid @RequestBody LicenseTokenRequest request) {
        return runtime.deactivate(request);
    }

    @PostMapping("/deactivate-by-preview")
    public Map<String, Object> deactivateByPreview(@Valid @RequestBody DeactivateByPreviewRequest request) {
        var user = currentUser.requireUser();
        return runtime.deactivateByPreview(request, user.getUserId(), user.isAdmin());
    }

    @PostMapping("/info")
    public LicenseInfoResponse info(@Valid @RequestBody LicenseTokenRequest request) {
        return runtime.info(request);
    }

    @GetMapping("/my-licenses")
    public java.util.List<Map<String, Object>> myLicenses() {
        return runtime.myLicenses(currentUser.requireUserId());
    }

    @PostMapping("/{licenseKey}/set-seat-limit")
    public Map<String, Object> setSeatLimit(
            @PathVariable("licenseKey") String licenseKey,
            @Valid @RequestBody SetLicenseSeatLimitRequest request
    ) {
        var user = currentUser.requireUser();
        return runtime.setSeatLimit(licenseKey, request.newLimit(), user.getUserId(), user.isAdmin());
    }

    @GetMapping("/{licenseKey}/members")
    public Map<String, Object> listMembers(@PathVariable("licenseKey") String licenseKey) {
        var user = currentUser.requireUser();
        return runtime.listMembers(licenseKey, user.getUserId(), user.isAdmin());
    }

    @PostMapping("/{licenseKey}/invite")
    public Map<String, Object> inviteMember(
            @PathVariable("licenseKey") String licenseKey,
            @Valid @RequestBody InviteLicenseMemberRequest request
    ) {
        var user = currentUser.requireUser();
        return runtime.inviteMember(licenseKey, request.resolveIdentifier(), user.getUserId(), user.isAdmin());
    }

    @PostMapping("/{licenseKey}/remove-member")
    public Map<String, Object> removeMember(
            @PathVariable("licenseKey") String licenseKey,
            @Valid @RequestBody RemoveLicenseMemberRequest request
    ) {
        var user = currentUser.requireUser();
        return runtime.removeMember(licenseKey, request.accountId(), user.getUserId(), user.isAdmin());
    }

    @GetMapping("/{licenseKey}/devices")
    public Map<String, Object> listDevices(@PathVariable("licenseKey") String licenseKey) {
        var user = currentUser.requireUser();
        return runtime.listDevices(licenseKey, user.getUserId(), user.isAdmin());
    }

    @PostMapping("/{licenseKey}/devices/{deviceId}/deactivate")
    public Map<String, Object> deactivateDevice(
            @PathVariable("licenseKey") String licenseKey,
            @PathVariable("deviceId") String deviceId
    ) {
        var user = currentUser.requireUser();
        return runtime.deactivateDevice(licenseKey, deviceId, user.getUserId(), user.isAdmin());
    }
}
