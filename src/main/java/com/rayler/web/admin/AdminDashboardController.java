package com.rayler.web.admin;

import com.rayler.domain.community.CommunityReplyRepository;
import com.rayler.domain.community.CommunityThreadRepository;
import com.rayler.domain.license.LicenseRepository;
import com.rayler.domain.news.NewsCommentRepository;
import com.rayler.domain.news.NewsPostRepository;
import com.rayler.domain.payment.DiscountCodeRepository;
import com.rayler.domain.payment.OrderRepository;
import com.rayler.domain.product.ProductRepository;
import com.rayler.domain.review.ProductReviewRepository;
import com.rayler.domain.support.SupportTicketRepository;
import com.rayler.domain.user.UserRepository;
import com.rayler.license.LicenseService;
import com.rayler.payment.PaymentService;
import com.rayler.product.ProductService;
import com.rayler.security.CurrentUser;
import jakarta.persistence.EntityManager;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@ir.mira.authorization.MiraAuthorize(roles = {"admin", "superuser"})
@RequestMapping("/v1/admin")
public class AdminDashboardController {
    private final CurrentUser currentUser;
    private final LicenseService licenses;
    private final PaymentService payments;
    private final SupportTicketRepository supportTickets;
    private final ProductReviewRepository reviews;
    private final CommunityThreadRepository threads;
    private final CommunityReplyRepository communityReplies;
    private final ProductService products;
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final ProductRepository productRepository;
    private final LicenseRepository licenseRepository;
    private final NewsPostRepository newsPosts;
    private final NewsCommentRepository newsComments;
    private final DiscountCodeRepository discountCodes;
    private final EntityManager em;

    public AdminDashboardController(CurrentUser currentUser, LicenseService licenses, PaymentService payments,
                                    SupportTicketRepository supportTickets, ProductReviewRepository reviews,
                                    CommunityThreadRepository threads, CommunityReplyRepository communityReplies,
                                    ProductService products, OrderRepository orderRepository,
                                    UserRepository userRepository, ProductRepository productRepository,
                                    LicenseRepository licenseRepository, NewsPostRepository newsPosts,
                                    NewsCommentRepository newsComments, DiscountCodeRepository discountCodes,
                                    EntityManager em) {
        this.currentUser=currentUser; this.licenses=licenses; this.payments=payments;
        this.supportTickets=supportTickets; this.reviews=reviews; this.threads=threads;
        this.communityReplies=communityReplies; this.products=products;
        this.orderRepository=orderRepository; this.userRepository=userRepository;
        this.productRepository=productRepository; this.licenseRepository=licenseRepository;
        this.newsPosts=newsPosts; this.newsComments=newsComments; this.discountCodes=discountCodes;
        this.em=em;
    }

    @GetMapping("/accounts/search")
    public Object searchAccounts(@RequestParam("q") String q, @RequestParam(defaultValue="20" , name = "limit") int limit) {
        currentUser.requireAdmin(); return licenses.adminSearchUsers(q,limit,0);
    }

    @GetMapping("/orders")
    public Object orders(@RequestParam(required = false , name = "status") String status,
                                    @RequestParam(required = false, name = "account_id") String accountId,
                                    @RequestParam(defaultValue = "50" , name = "limit") int limit,
                                    @RequestParam(defaultValue = "0" , name = "offset") int offset) {
        currentUser.requireAdmin();
        return payments.adminOrders(status, accountId, limit, offset);
    }

    /**
     * Expanded platform overview: 4x the original surface so the owner gets a
     * complete picture - revenue windows, growth, moderation queues, content
     * stats, discount usage, community health and live presence.
     */
    @GetMapping("/stats")
    public Object stats() {
        currentUser.requireAdmin();
        Map<String,Object> result=new LinkedHashMap<>(licenses.adminStats());

        // --- orders & revenue ---
        Map<String,Object> orders = new LinkedHashMap<>(payments.adminOrderStats());
        orders.put("paidRevenueTotal", paidRevenue(null));
        orders.put("paidRevenueToday", paidRevenue(Instant.now().minus(1, ChronoUnit.DAYS)));
        orders.put("paidRevenue7d", paidRevenue(Instant.now().minus(7, ChronoUnit.DAYS)));
        orders.put("paidRevenue30d", paidRevenue(Instant.now().minus(30, ChronoUnit.DAYS)));
        orders.put("averageOrderValue", averageOrderValue());
        orders.put("failed", orderRepository.countByStatus("failed"));
        orders.put("pending", orderRepository.countByStatus("pending"));
        result.put("orders", orders);

        // --- accounts & growth ---
        Map<String,Object> accounts = new LinkedHashMap<>();
        accounts.put("total", userRepository.count());
        accounts.put("active", userRepository.countByStatus("active"));
        accounts.put("suspended", userRepository.countByStatus("suspended"));
        accounts.put("banned", userRepository.countByStatus("banned"));
        accounts.put("newToday", countSince("select count(u.userId) from com.rayler.domain.user.User u where u.createdAt >= :since", Instant.now().minus(1, ChronoUnit.DAYS)));
        accounts.put("new7d", countSince("select count(u.userId) from com.rayler.domain.user.User u where u.createdAt >= :since", Instant.now().minus(7, ChronoUnit.DAYS)));
        accounts.put("new30d", countSince("select count(u.userId) from com.rayler.domain.user.User u where u.createdAt >= :since", Instant.now().minus(30, ChronoUnit.DAYS)));
        accounts.put("admins", userRepository.findAll().stream().filter(u -> u.isAdmin() || u.isSuperAdmin() || u.isOwner()).count());
        accounts.put("twoFactorUsers", em.createQuery("select count(u.userId) from com.rayler.domain.user.User u where u.twoFactorChannel <> 'none'", Long.class).getSingleResult());
        result.put("accounts_detail", accounts);

        // --- products & content ---
        Map<String,Object> contentStats = new LinkedHashMap<>();
        contentStats.put("total", productRepository.countByStatus("active"));
        contentStats.put("archived", productRepository.countByStatus("deleted"));
        contentStats.put("publishedIntel", em.createQuery("select count(p.id) from com.rayler.domain.news.NewsPost p where p.status='published'", Long.class).getSingleResult());
        contentStats.put("draftIntel", em.createQuery("select count(p.id) from com.rayler.domain.news.NewsPost p where p.status='draft'", Long.class).getSingleResult());
        result.put("products_detail", contentStats);

        // --- licenses ---
        Map<String,Object> licenseStats = new LinkedHashMap<>();
        licenseStats.put("active", licenseRepository.countByStatus("active"));
        licenseStats.put("suspended", licenseRepository.countByStatus("suspended"));
        licenseStats.put("revoked", licenseRepository.countByStatus("revoked"));
        long expiringSoon = em.createQuery("select count(l.id) from com.rayler.domain.license.License l where l.status='active' and l.expiresAt is not null and l.expiresAt between :from and :to", Long.class)
                .setParameter("from", Instant.now()).setParameter("to", Instant.now().plus(7, ChronoUnit.DAYS)).getSingleResult();
        licenseStats.put("expiringWithin7d", expiringSoon);
        result.put("licenses_detail", licenseStats);

        // --- discounts ---
        Map<String,Object> discounts = new LinkedHashMap<>();
        discounts.put("totalCodes", discountCodes.count());
        discounts.put("activeCodes", em.createQuery("select count(d.id) from com.rayler.domain.payment.DiscountCode d where d.active = true", Long.class).getSingleResult());
        discounts.put("totalRedemptions", em.createQuery("select coalesce(sum(d.usedCount),0) from com.rayler.domain.payment.DiscountCode d", Long.class).getSingleResult());
        result.put("discounts", discounts);

        // --- support ---
        result.put("support", Map.of("open", supportTickets.countByStatus("open"),
                "waitingUser", supportTickets.countByStatus("waiting_user"),
                "inProgress", supportTickets.countByStatus("in_progress"),
                "resolved", supportTickets.countByStatus("resolved"),
                "closed", supportTickets.countByStatus("closed")));

        // --- moderation queues ---
        result.put("reviews", Map.of("published", reviews.countByStatus("published"),
                "pending", reviews.countByStatus("pending"), "hidden", reviews.countByStatus("hidden")));
        Map<String,Object> community = new LinkedHashMap<>();
        community.put("openThreads", threads.countByStatus("open"));
        community.put("hiddenThreads", threads.countByStatus("hidden"));
        community.put("lockedThreads", threads.countByStatus("locked"));
        community.put("pendingThreads", threads.countByStatus("pending_approval"));
        community.put("pendingReplies", communityReplies.countByStatus("pending_approval"));
        community.put("publishedReplies", communityReplies.countByStatus("published"));
        result.put("community", community);
        result.put("intel_comments", Map.of("approved", newsComments.countByStatus("approved"),
                "pending", newsComments.countByStatus("pending"), "rejected", newsComments.countByStatus("rejected")));

        // --- revenue leaders (top products by paid orders) ---
        List<Object[]> topRows = em.createQuery(
                "select p.code, p.displayName, count(o.id), coalesce(sum(o.totalAmount),0) from com.rayler.domain.payment.Order o " +
                "join com.rayler.domain.payment.OrderItem i on i.orderId = o.id " +
                "join com.rayler.domain.product.Product p on p.id = i.productId " +
                "where o.status='paid' group by p.code, p.displayName order by count(o.id) desc", Object[].class)
                .setMaxResults(6).getResultList();
        List<Map<String,Object>> topProducts = topRows.stream().map(row -> {
            Map<String,Object> item = new LinkedHashMap<>();
            item.put("code", row[0]); item.put("name", row[1]);
            item.put("orders", row[2]); item.put("revenue", row[3]);
            return item;
        }).toList();
        result.put("top_products", topProducts);

        result.put("product_presence", products.adminLiveSummary());
        return result;
    }

    private Long paidRevenue(Instant since) {
        String jpql = since == null
                ? "select coalesce(sum(o.totalAmount),0) from com.rayler.domain.payment.Order o where o.status='paid'"
                : "select coalesce(sum(o.totalAmount),0) from com.rayler.domain.payment.Order o where o.status='paid' and o.paidAt >= :since";
        var query = em.createQuery(jpql, Long.class);
        if (since != null) query.setParameter("since", since);
        return query.getSingleResult();
    }

    private Long averageOrderValue() {
        Long count = orderRepository.countByStatus("paid");
        if (count == null || count == 0) return 0L;
        return paidRevenue(null) / count;
    }

    private Long countSince(String jpql, Instant since) {
        return em.createQuery(jpql, Long.class).setParameter("since", since).getSingleResult();
    }
}
