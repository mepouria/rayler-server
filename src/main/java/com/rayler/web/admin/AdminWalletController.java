package com.rayler.web.admin;

import com.rayler.security.CurrentUser;
import com.rayler.wallet.WalletService;
import ir.mira.authorization.MiraAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Admin wallet console: ledger, manual adjustments, withdrawal queue. */
@RestController
@RequestMapping("/v1/admin/wallet")
@MiraAuthorize(roles = {"admin", "superuser", "owner"})
public class AdminWalletController {

    private final WalletService wallet;
    private final CurrentUser current;

    public AdminWalletController(WalletService wallet, CurrentUser current) {
        this.wallet = wallet; this.current = current;
    }

    @GetMapping("/transactions")
    public Map<String, Object> transactions(@RequestParam(required = false) String q,
                                            @RequestParam(required = false) String type,
                                            @RequestParam(required = false) String status,
                                            @RequestParam(required = false, defaultValue = "0") Integer page,
                                            @RequestParam(required = false, defaultValue = "20") Integer size) {
        current.requireAdmin();
        return wallet.adminTransactions(q, type, status, page == null ? 0 : page, size == null ? 20 : size);
    }

    /** Charge (or correct) a user's wallet manually. Negative amount debits. */
    @PostMapping("/adjust")
    public Map<String, Object> adjust(@RequestBody Map<String, Object> body) {
        long adminId = current.requireAdmin().getUserId();
        return wallet.adminAdjust(adminId, body);
    }

    @PostMapping("/withdrawals/{transactionId}/complete")
    public Map<String, Object> completeWithdrawal(@PathVariable String transactionId) {
        long adminId = current.requireAdmin().getUserId();
        return wallet.completeWithdrawal(adminId, transactionId);
    }

    @PostMapping("/withdrawals/{transactionId}/reject")
    public Map<String, Object> rejectWithdrawal(@PathVariable String transactionId) {
        long adminId = current.requireAdmin().getUserId();
        return wallet.rejectWithdrawal(adminId, transactionId);
    }
}
