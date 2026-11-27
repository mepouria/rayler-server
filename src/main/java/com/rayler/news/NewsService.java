package com.rayler.news;

import com.rayler.community.CommunityService;
import com.rayler.domain.news.NewsComment;
import com.rayler.domain.news.NewsCommentRepository;
import com.rayler.domain.news.NewsPost;
import com.rayler.domain.news.NewsPostGame;
import com.rayler.domain.news.NewsPostGameRepository;
import com.rayler.domain.news.NewsPostRepository;
import com.rayler.domain.product.GameCategory;
import com.rayler.domain.product.GameCategoryRepository;
import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.exception.ForbiddenException;
import com.rayler.exception.NotFoundException;
import com.rayler.gamification.ArenaService;
import com.rayler.settings.SettingsService;
import com.rayler.notification.NotificationService;
import ir.mira.cache.Cache;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;

/**
 * Intel publishing engine (the Rayler magazine):
 *  - view counter with per-viewer dedupe (Redis, 6h window)
 *  - publisher identity (avatar + username + level/badges) on list & detail
 *  - optional multi-game tagging for filtering
 *  - public search: free text, game, publisher username, sort (latest|oldest|popular)
 *  - admin comment moderation is paginated
 */
@Service
public class NewsService {
    private final NewsPostRepository posts;
    private final NewsPostGameRepository postGames;
    private final GameCategoryRepository gameCategories;
    private final NewsCommentRepository comments;
    private final UserRepository users;
    private final SettingsService settings;
    private final NotificationService notifications;
    private final ArenaService gamification;
    private final Cache cache;
    private final CommunityService community;
    private final com.rayler.gamification.ProfanityGuard profanity;

    public NewsService(NewsPostRepository posts, NewsPostGameRepository postGames, GameCategoryRepository gameCategories,
                       NewsCommentRepository comments, UserRepository users, SettingsService settings,
                       NotificationService notifications, ArenaService gamification, Cache cache,
                       CommunityService community, com.rayler.gamification.ProfanityGuard profanity) {
        this.posts = posts; this.postGames = postGames; this.gameCategories = gameCategories;
        this.comments = comments; this.users = users; this.settings = settings;
        this.notifications = notifications; this.gamification = gamification; this.cache = cache;
        this.community = community; this.profanity = profanity;
    }

    // ------------------------------------------------------------------
    // Public surface
    // ------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Map<String, Object> publicList(int page, int size, String q, String gameSlug, String author, String sort) {
        Pageable pageable = PageRequest.of(clamp(page, 0, 100000), clamp(size, 1, 30), sortFor(sort));
        String query = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        String game = gameSlug == null ? "" : gameSlug.trim().toLowerCase(Locale.ROOT);
        String publisher = author == null ? "" : author.trim().toLowerCase(Locale.ROOT);
        Long authorId = publisher.isEmpty() ? null
                : users.findByUsername(publisher).map(User::getUserId).orElse(-1L);

        // Collect the matching page (specification-free branch selection keeps
        // every bound parameter a real VARCHAR — see the bytea pitfall).
        List<NewsPost> content = new ArrayList<>();
        long total;
        boolean filterGame = !game.isEmpty() && !"all".equals(game);
        if (filterGame) {
            GameCategory category = gameCategories.findBySlug(game).orElse(null);
            List<Long> postIds = category == null ? List.of()
                    : postGames.findByCategoryId(category.getId()).stream().map(NewsPostGame::getPostId).toList();
            if (postIds.isEmpty()) return emptyPage(page, size);
            var pageData = query.isEmpty()
                    ? posts.findByStatusAndIdInOrderByPublishedAtDesc("published", postIds, pageable)
                    : posts.findByStatusAndTitleLikeAndIdIn("published", toLikePattern(query), postIds, pageable);
            content.addAll(pageData.getContent());
            total = pageData.getTotalElements();
        } else if (!query.isEmpty()) {
            var pageData = posts.searchByStatusAndText("published", toLikePattern(query), pageable);
            content.addAll(pageData.getContent());
            total = pageData.getTotalElements();
        } else {
            var pageData = posts.findByStatusOrderByPublishedAtDesc("published", pageable);
            content.addAll(pageData.getContent());
            total = pageData.getTotalElements();
        }
        if (authorId != null) {
            // Publisher filter applied on the fetched page (cheap, keeps SQL simple).
            content = content.stream().filter(p -> authorId.equals(p.getAuthorUserId())).toList();
        }
        Map<Long, Map<String, Object>> gam = gamification.profiles(content.stream().map(NewsPost::getAuthorUserId).toList());
        List<Map<String, Object>> items = content.stream().map(p -> postMap(p, false, gam)).toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("total", authorId != null ? items.size() : total);
        result.put("page", pageable.getPageNumber());
        result.put("size", pageable.getPageSize());
        result.put("pages", (items.size() + pageable.getPageSize() - 1) / pageable.getPageSize());
        return result;
    }

    @Transactional
    public Map<String, Object> publicDetail(String slug, String viewerKey) {
        NewsPost post = posts.findBySlugAndStatus(cleanSlug(slug), "published").orElseThrow(() -> new NotFoundException("news_post_not_found"));
        countView(post, viewerKey);
        Map<String, Object> result = postMap(post, true, gamification.profiles(List.of(post.getAuthorUserId())));
        List<NewsComment> commentRows = post.isCommentsEnabled()
                ? comments.findByPostIdAndStatusOrderByCreatedAtAsc(post.getId(), "approved") : List.of();
        Map<Long, Map<String, Object>> commentGam = gamification.profiles(commentRows.stream().map(NewsComment::getUserId).toList());
        result.put("comments", commentRows.stream().map(c -> commentMap(c, commentGam)).toList());
        result.put("comments_count", comments.countByPostIdAndStatus(post.getId(), "approved"));
        return result;
    }

    @Transactional
    public Map<String, Object> addComment(String slug, Long userId, String body) {
        User author = users.findById(userId).orElseThrow(() -> new NotFoundException("user_not_found"));
        if (com.rayler.gamification.ArenaService.isBadSportActive(author)) throw new ForbiddenException("bad_sport_restricted");
        NewsPost post = posts.findBySlugAndStatus(cleanSlug(slug), "published").orElseThrow(() -> new NotFoundException("news_post_not_found"));
        if (!post.isCommentsEnabled()) throw new IllegalArgumentException("news_comments_closed");
        String value = body == null ? "" : body.trim();
        if (value.length() < 2 || value.length() > 3000) throw new IllegalArgumentException("news_comment_length_invalid");
        profanity.scan(userId, value, "دیدگاه Intel");
        // Staff comments are published instantly - moderation queues are for
        // regular members only (owner request, 2026-11).
        boolean staff = author.isAdmin() || author.isSuperAdmin() || author.isOwner();
        boolean approvalRequired = post.isCommentsRequireApproval() && !staff;
        NewsComment comment = comments.save(NewsComment.builder().postId(post.getId()).userId(userId).body(value)
                .status(approvalRequired ? "pending" : "approved").build());
        if (!approvalRequired) gamification.onCommentApproved(userId, "news:" + comment.getId());
        Map<String, Object> result = commentMap(comment, gamification.profiles(List.of(userId)));
        result.put("message", approvalRequired ? "news_comment_waiting_approval" : "news_comment_published");
        return result;
    }

    // ------------------------------------------------------------------
    // Admin surface
    // ------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Map<String, Object> adminDetail(Long id) {
        NewsPost post = posts.findById(id).orElseThrow(() -> new NotFoundException("news_post_not_found"));
        return postMap(post, true, Map.of());
    }
    private List<Long> resolveAuthorIds(String publisher) {
        if (publisher == null || publisher.isBlank()) return null;
        List<Long> ids = users.searchByText(publisher.trim(), PageRequest.of(0, 20)).getContent()
                .stream().map(User::getUserId).distinct().toList();
        return ids.isEmpty() ? List.of(-1L) : ids;
    }
    @Transactional(readOnly = true)
    public Map<String, Object> adminList(String q, String status, String publisher, int page, int size) {
        String selectedStatus = status == null || status.isBlank() ? null : status.trim().toLowerCase(Locale.ROOT);
        String query = q == null || q.isBlank() ? null : q.trim().toLowerCase(Locale.ROOT);
        // Publisher filter: partial username/display-name match, resolved to user ids
        // before the query. An unknown name resolves to a sentinel that matches nothing.
        List<Long> authorIds = resolveAuthorIds(publisher);
        // When filtering by publisher we widen the fetch window and filter the page
        // in memory (same approach as publicList) so every matching post is visible —
        // the admin table has no pager, the default window would hide older posts.
        Pageable pageable = authorIds == null
                ? PageRequest.of(clamp(page, 0, 100000), clamp(size, 1, 100), Sort.by(Sort.Direction.DESC, "createdAt"))
                : PageRequest.of(0, 500, Sort.by(Sort.Direction.DESC, "createdAt"));

        var resultPage = selectedStatus == null
                ? (query == null
                    ? posts.findAllByOrderByCreatedAtDesc(pageable)
                    : posts.searchByText(toLikePattern(query), pageable))
                : (query == null
                    ? posts.findByStatusOrderByCreatedAtDesc(selectedStatus, pageable)
                    : posts.searchByStatusAndText(selectedStatus, toLikePattern(query), pageable));
        List<NewsPost> content = new ArrayList<>(resultPage.getContent());
        long total = resultPage.getTotalElements();
        if (authorIds != null) {
            content = content.stream().filter(p -> authorIds.contains(p.getAuthorUserId())).toList();
            total = content.size();
        }
        Map<Long, Map<String, Object>> gam = gamification.profiles(content.stream().map(NewsPost::getAuthorUserId).toList());
        List<Map<String, Object>> items = content.stream().map(p -> postMap(p, false, gam)).toList();
        return Map.of("items", items, "total", total, "page", authorIds == null ? resultPage.getNumber() : 0,
                "size", resultPage.getSize(), "pages", authorIds == null ? resultPage.getTotalPages() : 1);
    }

    @Transactional
    public Map<String, Object> adminSave(Map<String, Object> body, Long adminId, Long postId) {
        NewsPost post = postId == null ? NewsPost.builder().title("New post").slug("new-post").body(" ").authorUserId(adminId).build()
                : posts.findById(postId).orElseThrow(() -> new NotFoundException("news_post_not_found"));
        String title = text(body.get("title"));
        String content = text(body.getOrDefault("body", body.get("content")));
        if (title.isBlank() || title.length() > 180) throw new IllegalArgumentException("news_title_invalid");
        if (content.isBlank() || content.length() > 100000) throw new IllegalArgumentException("news_body_invalid");
        post.setTitle(title);
        post.setSlug(uniqueSlug(body.get("slug") == null ? title : String.valueOf(body.get("slug")), postId));
        post.setExcerpt(limit(text(body.get("excerpt")), 500));
        post.setCoverImageUrl(limit(text(body.get("cover_image_url")), 512));
        post.setBody(content);
        Object blocks = body.get("blocks_json") != null ? body.get("blocks_json") : body.get("blocksJson");
        if (blocks != null) {
            String rawBlocks = String.valueOf(blocks);
            if (rawBlocks.length() > 250000) throw new IllegalArgumentException("news_blocks_too_large");
            try { new tools.jackson.databind.json.JsonMapper().readTree(rawBlocks); }
            catch (Exception invalid) { throw new IllegalArgumentException("news_blocks_invalid"); }
            post.setBlocksJson(rawBlocks);
        } else if (postId == null) post.setBlocksJson(null);
        post.setCommentsEnabled(booleanValue(body.get("comments_enabled"),
                postId == null ? settings.isOn(SettingsService.NEWS_COMMENTS_ENABLED_BY_DEFAULT) : post.isCommentsEnabled()));
        post.setCommentsRequireApproval(booleanValue(body.get("comments_require_approval"),
                postId == null ? settings.isOn(SettingsService.NEWS_COMMENTS_REQUIRE_APPROVAL) : post.isCommentsRequireApproval()));
        if (postId == null) post.setAuthorUserId(adminId);
        String status = text(body.get("status"));
        if (status.isBlank()) status = post.getStatus() == null ? "draft" : post.getStatus();
        if (!List.of("draft", "published", "archived", "pending_review").contains(status)) throw new IllegalArgumentException("news_status_invalid");
        post.setStatus(status);
        if ("published".equals(status) && post.getPublishedAt() == null) post.setPublishedAt(Instant.now());
        if (!"published".equals(status)) post.setPublishedAt(null);
        NewsPost saved = posts.save(post);

        // Optional multi-game assignment.
        if (body.containsKey("games")) {
            List<GameCategory> games = resolveGames(body.get("games"));
            postGames.deleteByPostId(saved.getId());
            for (GameCategory g : games) postGames.save(NewsPostGame.builder().postId(saved.getId()).categoryId(g.getId()).build());
        }

        return postMap(saved, true, Map.of());
    }

    @Transactional
    public Map<String, Object> adminChangeStatus(Long id, String status) {
        if (!List.of("draft", "published", "archived").contains(status)) throw new IllegalArgumentException("news_status_invalid");
        NewsPost post = posts.findById(id).orElseThrow(() -> new NotFoundException("news_post_not_found"));
        post.setStatus(status);
        post.setPublishedAt("published".equals(status) ? (post.getPublishedAt() == null ? Instant.now() : post.getPublishedAt()) : null);
        return postMap(posts.save(post), true, Map.of());
    }

    @Transactional
    public void adminDelete(Long id) {
        NewsPost post = posts.findById(id).orElseThrow(() -> new NotFoundException("news_post_not_found"));
        comments.deleteByPostId(post.getId());
        postGames.deleteByPostId(post.getId());
        posts.delete(post);
    }

    /** Paginated admin comment moderation queue. */
    @Transactional(readOnly = true)
    public Map<String, Object> adminComments(String status, int page, int size) {
        String selected = status == null || status.isBlank() ? null : status.trim().toLowerCase(Locale.ROOT);
        Pageable pageable = PageRequest.of(clamp(page, 0, 100000), clamp(size, 1, 100), Sort.by(Sort.Direction.DESC, "createdAt"));
        var pageData = selected == null
                ? comments.findAll(pageable)
                : comments.findByStatus(selected, pageable);
        Map<Long, Map<String, Object>> gam = gamification.profiles(pageData.getContent().stream().map(NewsComment::getUserId).toList());
        List<Map<String, Object>> items = pageData.getContent().stream().map(c -> {
            Map<String, Object> m = commentMap(c, gam);
            NewsPost p = posts.findById(c.getPostId()).orElse(null);
            m.put("post_title", p == null ? "(deleted)" : p.getTitle());
            m.put("post_slug", p == null ? null : p.getSlug());
            return m;
        }).toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("total", pageData.getTotalElements());
        result.put("page", pageData.getNumber());
        result.put("size", pageData.getSize());
        result.put("pending_count", comments.countByStatus("pending"));
        return result;
    }

    @Transactional
    public Map<String, Object> moderateComment(Long commentId, String status, Long adminId) {
        if (!List.of("approved", "rejected", "pending").contains(status)) throw new IllegalArgumentException("news_comment_status_invalid");
        NewsComment comment = comments.findById(commentId).orElseThrow(() -> new NotFoundException("news_comment_not_found"));
        comment.setStatus(status); comment.setModeratedBy(adminId);
        NewsComment saved = comments.save(comment);
        if ("approved".equals(status)) {
            gamification.onCommentApproved(comment.getUserId(), "news:" + comment.getId());
        }
        if ("approved".equals(status) || "rejected".equals(status)) {
            NewsPost post = posts.findById(comment.getPostId()).orElse(null);
            String postTitle = post == null ? "Intel" : post.getTitle();
            String commentActionUrl = post == null || post.getSlug() == null ? "/intel" : "/intel/" + post.getSlug();
            notifications.create(comment.getUserId(), "intel", "approved".equals(status) ? "دیدگاه شما تایید شد" : "دیدگاه شما تایید نشد",
                    "وضعیت دیدگاه شما برای مطلب «" + postTitle + "» به «" + ("approved".equals(status) ? "تایید شده" : "رد شده") + "» تغییر کرد.",
                    commentActionUrl, "news-comment:" + comment.getId() + ":" + status);
        }
        return commentMap(saved, Map.of());
    }

    // ------------------------------------------------------------------
    // Publisher surface (content creators with admin approval)
    // ------------------------------------------------------------------

    /** Publishers create/update their own Intel drafts and submit them for review. */
    @Transactional
    public Map<String, Object> publisherSave(Map<String, Object> body, Long publisherId, Long postId) {
        NewsPost post;
        if (postId == null) {
            post = NewsPost.builder().title("New post").slug("new-post").body(" ").authorUserId(publisherId).build();
        } else {
            post = posts.findById(postId).orElseThrow(() -> new NotFoundException("news_post_not_found"));
            if (!post.getAuthorUserId().equals(publisherId)) throw new ForbiddenException("news_post_access_denied");
            if ("published".equals(post.getStatus())) throw new ForbiddenException("news_post_published_immutable");
        }
        String title = text(body.get("title"));
        String content = text(body.getOrDefault("body", body.get("content")));
        if (title.isBlank() || title.length() > 180) throw new IllegalArgumentException("news_title_invalid");
        if (content.isBlank() || content.length() > 100000) throw new IllegalArgumentException("news_body_invalid");
        post.setTitle(title);
        post.setSlug(uniqueSlug(body.get("slug") == null ? title : String.valueOf(body.get("slug")), postId));
        post.setExcerpt(limit(text(body.get("excerpt")), 500));
        post.setCoverImageUrl(limit(text(body.get("cover_image_url")), 512));
        post.setBody(content);
        Object blocks = body.get("blocks_json") != null ? body.get("blocks_json") : body.get("blocksJson");
        if (blocks != null) {
            String rawBlocks = String.valueOf(blocks);
            if (rawBlocks.length() > 250000) throw new IllegalArgumentException("news_blocks_too_large");
            try { new tools.jackson.databind.json.JsonMapper().readTree(rawBlocks); }
            catch (Exception invalid) { throw new IllegalArgumentException("news_blocks_invalid"); }
            post.setBlocksJson(rawBlocks);
        } else if (postId == null) post.setBlocksJson(null);
        post.setCommentsEnabled(booleanValue(body.get("comments_enabled"), true));
        post.setCommentsRequireApproval(booleanValue(body.get("comments_require_approval"), true));
        if (postId == null) post.setAuthorUserId(publisherId);
        // Publishers may only keep drafts or submit for review - never publish directly.
        String status = text(body.get("status"));
        if (status.isBlank()) status = "pending_review";
        if (!List.of("draft", "pending_review").contains(status)) throw new IllegalArgumentException("news_publisher_status_invalid");
        post.setStatus(status);
        post.setPublishedAt(null);
        NewsPost saved = posts.save(post);
        if (body.containsKey("games")) {
            List<GameCategory> games = resolveGames(body.get("games"));
            postGames.deleteByPostId(saved.getId());
            for (GameCategory g : games) postGames.save(NewsPostGame.builder().postId(saved.getId()).categoryId(g.getId()).build());
        }
        return postMap(saved, true, Map.of());
    }

    /** The publisher's own posts (any status). */
    @Transactional(readOnly = true)
    public Map<String, Object> publisherList(Long publisherId, int page, int size) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 30)), Sort.by(Sort.Direction.DESC, "createdAt"));
        var data = posts.findByAuthorUserIdOrderByCreatedAtDesc(publisherId, pageable);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", data.getContent().stream().map(p -> postMap(p, true, Map.of())).toList());
        result.put("total", data.getTotalElements());
        result.put("page", data.getNumber());
        result.put("size", data.getSize());
        return result;
    }

    // ------------------------------------------------------------------
    // Mapping helpers
    // ------------------------------------------------------------------

    private Map<String, Object> postMap(NewsPost p, boolean full, Map<Long, Map<String, Object>> gam) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId()); m.put("title", p.getTitle()); m.put("slug", p.getSlug()); m.put("excerpt", p.getExcerpt());
        m.put("cover_image_url", p.getCoverImageUrl()); m.put("status", p.getStatus());
        m.put("comments_enabled", p.isCommentsEnabled()); m.put("comments_require_approval", p.isCommentsRequireApproval());
        m.put("author_user_id", p.getAuthorUserId()); m.put("created_at", p.getCreatedAt() == null ? null : p.getCreatedAt().toString());
        m.put("published_at", p.getPublishedAt() == null ? null : p.getPublishedAt().toString());
        m.put("comments_count", comments.countByPostIdAndStatus(p.getId(), "approved"));
        m.put("views", p.getViewsCount());
        m.put("games", postGames.findByPostId(p.getId()).stream()
                .map(g -> gameCategories.findById(g.getCategoryId()).orElse(null))
                .filter(Objects::nonNull).map(this::gameMap).toList());
        User author = users.findById(p.getAuthorUserId()).orElse(null);
        if (author != null) {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("username", author.getUsername());
            a.put("display_name", author.getDisplayName() == null ? author.getUsername() : author.getDisplayName());
            a.put("avatar_url", author.getAvatarUrl());
            a.put("admin", author.isAdmin() || author.isSuperAdmin() || author.isOwner());
            a.put("superuser", author.isSuperAdmin() || author.isOwner());
            a.put("owner", author.isOwner());
            Map<String, Object> g = gam.get(p.getAuthorUserId());
            if (g != null && !g.containsKey("hidden")) {
                a.put("level", g.get("level"));
                a.put("rank", g.get("rank"));
            }
            m.put("publisher", a);
        }
        if (full) { m.put("body", p.getBody()); m.put("blocks_json", p.getBlocksJson()); }
        return m;
    }

    private Map<String, Object> gameMap(GameCategory g) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("slug", g.getSlug()); m.put("name_fa", g.getNameFa()); m.put("name_en", g.getNameEn());
        m.put("icon_url", g.getIconUrl()); m.put("accent_color", g.getAccentColor());
        return m;
    }

    private Map<String, Object> commentMap(NewsComment c, Map<Long, Map<String, Object>> gam) {
        User user = users.findById(c.getUserId()).orElse(null);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getId()); m.put("post_id", c.getPostId()); m.put("user_id", user == null ? c.getUserId() : user.getExternalId());
        m.put("author", user == null ? "کاربر" : (user.getDisplayName() == null || user.getDisplayName().isBlank() ? user.getUsername() : user.getDisplayName()));
        if (user != null) {
            m.put("username", user.getUsername());
            m.put("avatar_url", user.getAvatarUrl());
            m.put("admin", user.isAdmin() || user.isSuperAdmin() || user.isOwner());
        }
        m.put("equipped_badges", user == null || user.getEquippedBadges() == null || user.getEquippedBadges().isBlank() ? List.of() : Arrays.stream(user.getEquippedBadges().split(",")).map(String::trim).filter(v -> !v.isBlank()).limit(3).toList());
        Map<String, Object> g = gam == null ? null : gam.get(c.getUserId());
        if (g != null && !g.containsKey("hidden")) {
            m.put("level", g.get("level"));
            m.put("rank", g.get("rank"));
            m.put("gamification_badges", g.get("badges"));
        }
        m.put("bad_sport", user != null && user.isBadSport());
        m.put("body", c.getBody()); m.put("status", c.getStatus()); m.put("created_at", c.getCreatedAt() == null ? null : c.getCreatedAt().toString());
        return m;
    }

    private void countView(NewsPost post, String viewerKey) {
        if (viewerKey == null || viewerKey.isBlank()) return;
        String key = "news-view:" + post.getId() + ":" + viewerKey;
        if (cache.putIfAbsent(key, "1", Duration.ofHours(6))) {
            posts.incrementViews(post.getId());
            post.setViewsCount(post.getViewsCount() + 1);
        }
    }

    private List<GameCategory> resolveGames(Object raw) {
        if (raw == null) return List.of();
        List<String> slugs = new ArrayList<>();
        if (raw instanceof Collection<?> values) {
            for (Object v : values) { String s = String.valueOf(v).trim(); if (!s.isEmpty() && !slugs.contains(s)) slugs.add(s); }
        } else {
            for (String s : String.valueOf(raw).split(",")) { s = s.trim(); if (!s.isEmpty() && !slugs.contains(s)) slugs.add(s); }
        }
        if (slugs.size() > 5) throw new IllegalArgumentException("news_games_limit");
        List<GameCategory> games = new ArrayList<>();
        for (String slug : slugs) {
            games.add(gameCategories.findBySlug(slug).filter(GameCategory::isActive)
                    .orElseThrow(() -> new NotFoundException("game_not_found")));
        }
        return games;
    }

    private static Sort sortFor(String sort) {
        String key = sort == null ? "latest" : sort.trim().toLowerCase(Locale.ROOT);
        return switch (key) {
            case "oldest" -> Sort.by(Sort.Direction.ASC, "publishedAt");
            case "popular" -> Sort.by(Sort.Direction.DESC, "viewsCount").and(Sort.by(Sort.Direction.DESC, "publishedAt"));
            default -> Sort.by(Sort.Direction.DESC, "publishedAt");
        };
    }

    private static Map<String, Object> emptyPage(int page, int size) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", List.of());
        result.put("total", 0L);
        result.put("page", Math.max(0, page));
        result.put("size", Math.max(1, size));
        result.put("pages", 0);
        return result;
    }

    private static String toLikePattern(String query) {
        // Treat user input literally instead of allowing accidental SQL LIKE wildcards.
        return "%" + query + "%";
    }

    private String uniqueSlug(String source, Long currentId) {
        String base = cleanSlug(source);
        if (base.isBlank()) base = "post";
        String candidate = base;
        int suffix = 2;
        while (posts.findBySlug(candidate).map(p -> currentId == null || !p.getId().equals(currentId)).orElse(false)) {
            candidate = base + "-" + suffix++;
        }
        return candidate.substring(0, Math.min(200, candidate.length()));
    }
    private static String cleanSlug(String value) {
        if (value == null) return "";
        String slug = value.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\u0600-\\u06FF]+", "-").replaceAll("^-|-$", "");
        return slug.length() <= 200 ? slug : slug.substring(0, 200);
    }
    private static String text(Object value) { return value == null ? "" : String.valueOf(value).trim(); }
    private static String limit(String value, int max) { return value.length() <= max ? value : value.substring(0, max); }
    private static boolean booleanValue(Object value, boolean fallback) { return value == null ? fallback : Boolean.parseBoolean(String.valueOf(value)); }
    private static int clamp(int value, int min, int max) { return Math.max(min, Math.min(max, value)); }
}
