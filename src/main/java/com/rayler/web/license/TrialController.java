package com.rayler.web.license;

import com.rayler.license.LicenseRuntimeService;
import com.rayler.license.dto.StartTrialRequest;
import com.rayler.license.dto.TrialResponse;
import com.rayler.license.dto.TrialStatusResponse;
import com.rayler.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1/trial")
public class TrialController {

    private final LicenseRuntimeService runtime;
    private final CurrentUser currentUser;

    public TrialController(LicenseRuntimeService runtime, CurrentUser currentUser) {
        this.runtime = runtime;
        this.currentUser = currentUser;
    }

    @PostMapping("/start")
    public TrialResponse start(@Valid @RequestBody StartTrialRequest request) {
        return runtime.startTrial(request, currentUser.requireUserId());
    }

    @GetMapping("/status")
    public TrialStatusResponse status(
            @RequestParam("product_id") String productId,
            @RequestParam("hwid") String hwid
    ) {
        return runtime.trialStatus(productId, hwid);
    }
}
