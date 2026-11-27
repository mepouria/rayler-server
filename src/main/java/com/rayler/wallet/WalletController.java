package com.rayler.wallet;

import com.rayler.security.CurrentUser;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** User-facing wallet endpoints. */
@RestController
@RequestMapping("/v1/wallet")
public class WalletController {

    private final WalletService wallet;
    private final CurrentUser current;

    public WalletController(WalletService wallet, CurrentUser current) {
        this.wallet = wallet; this.current = current;
    }

    @GetMapping
    public Map<String, Object> overview() {
        return wallet.overview(current.requireUserId());
    }

    @PostMapping("/charge")
    public Map<String, Object> charge(@RequestBody Map<String, Object> body) {
        return wallet.charge(current.requireUserId(), body);
    }

    @PostMapping("/withdraw")
    public Map<String, Object> withdraw(@RequestBody Map<String, Object> body) {
        return wallet.withdraw(current.requireUserId(), body);
    }
}
