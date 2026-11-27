package com.rayler.domain.community;
import org.springframework.data.domain.Page; import org.springframework.data.domain.Pageable; import org.springframework.data.jpa.repository.JpaRepository; import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying; import org.springframework.data.jpa.repository.Query; import org.springframework.data.repository.query.Param;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public interface CommunityThreadRepository extends JpaRepository<CommunityThread,Long>, JpaSpecificationExecutor<CommunityThread> {
 Optional<CommunityThread> findByExternalId(String externalId);
 long countByStatus(String status);
 long countByAuthorUserId(Long authorUserId);

    long countByAuthorUserIdAndCreatedAtAfter(Long authorUserId, java.time.Instant after);
 Page<CommunityThread> findByStatus(String status, Pageable pageable);
 Page<CommunityThread> findByAuthorUserIdOrderByCreatedAtDesc(Long authorUserId, Pageable pageable);
 long countByCategoryIdAndStatus(Long categoryId, String status);
 @Modifying @Query("update CommunityThread t set t.viewsCount=t.viewsCount+1 where t.id=:id") int incrementViews(@Param("id") Long id);
 @Query("select t.viewsCount from CommunityThread t where t.id=:id") Long findViewsCountById(@Param("id") Long id);
 Optional<CommunityThread> findFirstByAuthorUserIdAndStatusNotOrderByCreatedAtDesc(Long authorUserId, String status);
 boolean existsByAuthorUserIdAndProductIdAndStatusNot(Long authorUserId, Long productId, String status);

 // ------------------------------------------------------------------
 // Specification-based search (public + admin). Predicates are added only
 // when a filter value is present — no null parameters are ever bound to
 // SQL, which avoids the PostgreSQL "untyped null as bytea" failure.
 // ------------------------------------------------------------------

 default Page<CommunityThread> search(Long categoryId, String q, Long gameId, Long productId, List<Long> authorIds, Pageable pageable, String sort) {
  String query = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
  String sortKey = sort == null ? "latest" : sort.toLowerCase(Locale.ROOT);
  boolean unanswered = "unanswered".equals(sortKey) || "no-reply".equals(sortKey);
  return findAll((root, cq, cb) -> {
   List<Predicate> predicates = new ArrayList<>();
   predicates.add(root.get("status").in(List.of("open", "locked")));
   if (categoryId != null) predicates.add(cb.equal(root.get("categoryId"), categoryId));
   if (productId != null) predicates.add(cb.equal(root.get("productId"), productId));
   if (authorIds != null) predicates.add(root.get("authorUserId").in(authorIds));
   if (!query.isEmpty()) {
    String like = "%" + query + "%";
    predicates.add(cb.or(
      cb.like(cb.lower(root.get("title")), like),
      cb.like(cb.lower(root.get("body")), like)));
   }
   if (gameId != null) {
    var gameLink = cq.subquery(Long.class);
    var linkRoot = gameLink.from(CommunityThreadGame.class);
    gameLink.select(linkRoot.get("threadId")).where(
      cb.equal(linkRoot.get("categoryId"), gameId),
      cb.equal(linkRoot.get("threadId"), root.get("id")));
    predicates.add(cb.exists(gameLink));
   }
   if (unanswered) {
    var replyCount = cq.subquery(Long.class);
    var replyRoot = replyCount.from(CommunityReply.class);
    replyCount.select(cb.count(replyRoot.get("id"))).where(
      cb.equal(replyRoot.get("threadId"), root.get("id")),
      cb.equal(replyRoot.get("status"), "published"));
    predicates.add(cb.equal(replyCount, 0L));
   }
   jakarta.persistence.criteria.Predicate filter = cb.and(predicates.toArray(new Predicate[0]));
   // Ordering: pinned first, then the requested sort key.
   cq.where(filter);
   switch (sortKey) {
    case "popular" -> cq.orderBy(cb.desc(root.get("pinned")), cb.desc(root.get("viewsCount")), cb.desc(root.get("updatedAt")));
    case "hot" -> cq.orderBy(cb.desc(root.get("pinned")), cb.desc(root.get("updatedAt")));
    case "unanswered", "no-reply" -> cq.orderBy(cb.asc(root.get("createdAt")));
    default -> cq.orderBy(cb.desc(root.get("pinned")), cb.desc(root.get("updatedAt")));
   }
   return filter;
  }, pageable);
 }

 default Page<CommunityThread> adminSearch(String status, String q, Long gameId, List<Long> authorIds, Pageable pageable) {
  String query = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
  return findAll((root, cq, cb) -> {
   List<Predicate> predicates = new ArrayList<>();
   if (status != null && !status.isBlank()) predicates.add(cb.equal(cb.lower(root.get("status")), status.toLowerCase(Locale.ROOT)));
   if (authorIds != null) predicates.add(root.get("authorUserId").in(authorIds));
   if (!query.isEmpty()) {
    String like = "%" + query + "%";
    predicates.add(cb.or(
      cb.like(cb.lower(root.get("title")), like),
      cb.like(cb.lower(root.get("body")), like)));
   }
   if (gameId != null) {
    var gameLink = cq.subquery(Long.class);
    var linkRoot = gameLink.from(CommunityThreadGame.class);
    gameLink.select(linkRoot.get("threadId")).where(
      cb.equal(linkRoot.get("categoryId"), gameId),
      cb.equal(linkRoot.get("threadId"), root.get("id")));
    predicates.add(cb.exists(gameLink));
   }
   return cb.and(predicates.toArray(new Predicate[0]));
  }, pageable);
 }
}
