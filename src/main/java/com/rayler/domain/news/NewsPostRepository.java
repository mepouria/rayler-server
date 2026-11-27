package com.rayler.domain.news;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface NewsPostRepository extends JpaRepository<NewsPost, Long> {
    Optional<NewsPost> findBySlugAndStatus(String slug, String status);
    Optional<NewsPost> findBySlug(String slug);
    boolean existsBySlug(String slug);
    Page<NewsPost> findByStatusOrderByPublishedAtDesc(String status, Pageable pageable);
    Page<NewsPost> findAllByOrderByCreatedAtDesc(Pageable pageable);
    Page<NewsPost> findByAuthorUserIdOrderByCreatedAtDesc(Long authorUserId, Pageable pageable);

    Page<NewsPost> findByStatusOrderByCreatedAtDesc(String status, Pageable pageable);

    Page<NewsPost> findByStatusAndIdInOrderByPublishedAtDesc(String status, List<Long> ids, Pageable pageable);

    @Query("""
        select p from NewsPost p
        where p.status = :status and p.id in :ids
          and (lower(p.title) like :pattern or lower(p.slug) like :pattern)
        order by p.publishedAt desc
        """)
    Page<NewsPost> findByStatusAndTitleLikeAndIdIn(@Param("status") String status, @Param("pattern") String pattern,
                                                   @Param("ids") List<Long> ids, Pageable pageable);

    @Modifying
    @Query("update NewsPost p set p.viewsCount = p.viewsCount + 1 where p.id = :id")
    int incrementViews(@Param("id") Long id);

    @Query("""
        select p from NewsPost p
        where lower(p.title) like :pattern
           or lower(p.slug) like :pattern
        order by p.createdAt desc
        """)
    Page<NewsPost> searchByText(@Param("pattern") String pattern, Pageable pageable);

    @Query("""
        select p from NewsPost p
        where p.status = :status
          and (lower(p.title) like :pattern or lower(p.slug) like :pattern)
        order by p.createdAt desc
        """)
    Page<NewsPost> searchByStatusAndText(@Param("status") String status,
                                         @Param("pattern") String pattern,
                                         Pageable pageable);

}
