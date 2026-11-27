package com.rayler.web.license;

import com.rayler.license.LicenseService;
import com.rayler.security.CurrentUser;
import com.rayler.util.BaseResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/v1/licenses")
public class LicenseController {

    private final LicenseService licenses;
    private final CurrentUser currentUser;

    public LicenseController(LicenseService licenses, CurrentUser currentUser) {
        this.licenses = licenses;
        this.currentUser = currentUser;
    }

    @GetMapping("/mine")
    public ResponseEntity<?> mine() {
        return BaseResponse.ok(licenses.mine(currentUser.requireUserId()), "ok");
    }

    @PostMapping("/activate")
    public ResponseEntity<?> activate(@RequestBody Map<String, String> body) {
        String key = body.get("licenseKey");
        String hwid = body.get("hwid");
        String deviceName = body.get("deviceName");
        if (key == null || key.isBlank() || hwid == null || hwid.isBlank()) {
            return BaseResponse.response(null, "licenseKey_and_hwid_required", HttpStatus.BAD_REQUEST, null);
        }
        return BaseResponse.ok(
                licenses.activate(key, hwid, deviceName, currentUser.requireUserId()),
                "activated"
        );
    }

    @PostMapping("/heartbeat")
    public ResponseEntity<?> heartbeat(@RequestBody Map<String, String> body) {
        return BaseResponse.ok(
                licenses.heartbeat(body.get("licenseKey"), body.get("hwid"), currentUser.requireUserId()),
                "ok"
        );
    }

    @PostMapping("/{licenseKey}/members/invite")
    public ResponseEntity<?> invite(
            @PathVariable("licenseKey") String licenseKey,
            @RequestBody Map<String, String> body
    ) {
        return BaseResponse.ok(
                licenses.inviteMember(licenseKey, body.get("user"), currentUser.requireUserId()),
                "invited"
        );
    }

    @GetMapping("/{licenseKey}/members")
    public ResponseEntity<?> members(@PathVariable("licenseKey") String licenseKey) {
        return BaseResponse.ok(licenses.listMembers(licenseKey, currentUser.requireUserId()), "ok");
    }

    @PostMapping("/{licenseKey}/members/{memberUserId}/remove")
    public ResponseEntity<?> removeMember(
            @PathVariable("licenseKey") String licenseKey,
            @PathVariable("memberUserId") Long memberUserId
    ) {
        licenses.removeMember(licenseKey, memberUserId, currentUser.requireUserId());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{licenseKey}/devices")
    public ResponseEntity<?> devices(@PathVariable("licenseKey") String licenseKey) {
        return BaseResponse.ok(licenses.listDevices(licenseKey, currentUser.requireUserId()), "ok");
    }

    @PostMapping("/{licenseKey}/devices/{deviceId}/deactivate")
    public ResponseEntity<?> deactivateDevice(
            @PathVariable("licenseKey") String licenseKey,
            @PathVariable("deviceId") Long deviceId
    ) {
        licenses.deactivateDevice(licenseKey, deviceId, currentUser.requireUserId());
        return ResponseEntity.noContent().build();
    }
}