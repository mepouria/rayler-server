package com.rayler.community;

import com.rayler.domain.community.*;
import com.rayler.domain.news.NewsComment;
import com.rayler.domain.news.NewsCommentRepository;
import com.rayler.domain.news.NewsPostRepository;
import com.rayler.exception.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@Service
public class InteractionService {
    private static final Set<String> TYPES = Set.of("community_thread", "community_reply", "intel_post", "intel_comment");
    private final ContentReactionRepository reactions;
    private final CommunityThreadRepository threads;
    private final CommunityReplyRepository replies;
    private final NewsPostRepository posts;
    private final NewsCommentRepository comments;

    private final com.rayler.gamification.ArenaService arena;

    public InteractionService(ContentReactionRepository reactions, CommunityThreadRepository threads,
                              CommunityReplyRepository replies, NewsPostRepository posts,
                              NewsCommentRepository comments, com.rayler.gamification.ArenaService arena) {
        this.reactions = reactions; this.threads = threads; this.replies = replies;
        this.posts = posts; this.comments = comments; this.arena = arena;
    }

    @Transactional(readOnly = true)
    public Map<String,Object> stats(String type, String id, Long userId) {
        String targetType = normalize(type); String targetId = normalizeId(id);
        requireVisibleTarget(targetType, targetId);
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("target_type", targetType);
        result.put("target_id", targetId);
        result.put("count", reactions.countByTargetTypeAndTargetId(targetType, targetId));
        result.put("liked", userId != null && reactions.findByTargetTypeAndTargetIdAndUserId(targetType, targetId, userId).isPresent());
        return result;
    }

    @Transactional
    public Map<String,Object> toggle(String type, String id, Long userId) {
        if (userId == null) throw new IllegalArgumentException("authentication_required");
        String targetType = normalize(type); String targetId = normalizeId(id);
        requireVisibleTarget(targetType, targetId);
        var existing = reactions.findByTargetTypeAndTargetIdAndUserId(targetType, targetId, userId);
        boolean liked;
        if (existing.isPresent()) {
            reactions.delete(existing.get());
            liked = false;
        } else {
            Long authorId = authorOf(targetType, targetId).orElse(null);
            if (authorId != null && authorId.equals(userId)) {
                throw new com.rayler.exception.ForbiddenException("cannot_like_own_content");
            }
            reactions.save(ContentReaction.builder().targetType(targetType).targetId(targetId).userId(userId).build());
            liked = true;
            // XP for the author of the liked content (idempotent per reaction).
            if (authorId != null) arena.onLikeReceived(authorId, targetType, targetId, userId);
        }
        return Map.of("target_type", targetType, "target_id", targetId,
                "count", reactions.countByTargetTypeAndTargetId(targetType, targetId), "liked", liked);
    }

    /** Resolve the author of a likeable target (for XP attribution). */
    private java.util.Optional<Long> authorOf(String type, String id) {
        return switch (type) {
            case "community_thread" -> threads.findByExternalId(id).map(CommunityThread::getAuthorUserId);
            case "community_reply" -> replies.findByExternalId(id).map(CommunityReply::getAuthorUserId);
            case "intel_comment" -> {
                try {
                    yield comments.findById(Long.parseLong(id)).map(NewsComment::getUserId);
                } catch (NumberFormatException ignored) {
                    yield java.util.Optional.empty();
                }
            }
            case "intel_post" -> posts.findBySlugAndStatus(id, "published").map(com.rayler.domain.news.NewsPost::getAuthorUserId);
            default -> java.util.Optional.empty();
        };
    }

    private void requireVisibleTarget(String type, String id) {
        boolean exists = switch (type) {
            case "community_thread" -> threads.findByExternalId(id).map(t -> Set.of("open", "locked").contains(t.getStatus())).orElse(false);
            case "community_reply" -> replies.findByExternalId(id).map(r -> "published".equals(r.getStatus())).orElse(false);
            case "intel_post" -> posts.findBySlugAndStatus(id, "published").isPresent();
            case "intel_comment" -> {
                try { yield comments.findById(Long.parseLong(id)).map(c -> "approved".equals(c.getStatus())).orElse(false); }
                catch (NumberFormatException ignored) { yield false; }
            }
            default -> false;
        };
        if (!exists) throw new NotFoundException("interaction_target_not_found");
    }

    private static String normalize(String type) {
        String value = type == null ? "" : type.trim().toLowerCase();
        if (!TYPES.contains(value)) throw new IllegalArgumentException("unsupported_interaction_target");
        return value;
    }
    private static String normalizeId(String value) {
        if (value == null || value.isBlank() || value.trim().length() > 100) throw new IllegalArgumentException("invalid_interaction_target_id");
        return value.trim();
    }
}
