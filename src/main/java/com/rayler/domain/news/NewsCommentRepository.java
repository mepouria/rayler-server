package com.rayler.domain.news;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface NewsCommentRepository extends JpaRepository<NewsComment, Long> {
    List<NewsComment> findByPostIdAndStatusOrderByCreatedAtAsc(Long postId, String status);
    List<NewsComment> findByPostIdOrderByCreatedAtDesc(Long postId);
    long countByPostIdAndStatus(Long postId, String status);
    long countByUserIdAndStatus(Long userId, String status);
    List<NewsComment> findByUserIdOrderByCreatedAtDesc(Long userId);
    void deleteByPostId(Long postId);
    Page<NewsComment> findByStatus(String status, Pageable pageable);
    long countByStatus(String status);
}
