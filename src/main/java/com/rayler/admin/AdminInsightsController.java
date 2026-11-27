package com.rayler.admin;

import com.rayler.domain.payment.OrderRepository;
import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.security.CurrentUser;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;

@RestController
@RequestMapping("/v1/admin/insights")
public class AdminInsightsController {
    private final OrderRepository orders;
    private final UserRepository users;
    private final CurrentUser current;
    public AdminInsightsController(OrderRepository orders, UserRepository users, CurrentUser current){this.orders=orders;this.users=users;this.current=current;}

    /** Superuser-only paid-revenue ranking; cancelled/pending orders are excluded. */
    @GetMapping("/top-buyers")
    public Map<String,Object> topBuyers(@RequestParam(defaultValue="10") int limit){
        current.requireAdmin();
        int safe=Math.max(1,Math.min(limit,50));
        List<Map<String,Object>> items=new ArrayList<>();
        for(Object[] row:orders.topPayingAccounts(PageRequest.of(0,safe))){
            Long userId=((Number)row[0]).longValue();
            User user=users.findById(userId).orElse(null);
            if(user==null)continue;
            Map<String,Object> item=new LinkedHashMap<>();
            item.put("account_id",user.getExternalId());item.put("username",user.getUsername());
            item.put("email",user.getEmail());item.put("phone",user.getPhone());
            item.put("paid_orders",((Number)row[1]).longValue());item.put("paid_total_irr",((Number)row[2]).longValue());
            items.add(item);
        }
        return Map.of("items",items);
    }
}
