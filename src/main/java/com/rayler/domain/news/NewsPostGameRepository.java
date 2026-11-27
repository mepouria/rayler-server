package com.rayler.domain.news;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface NewsPostGameRepository extends JpaRepository<NewsPostGame, Long> {
    List<NewsPostGame> findByPostId(Long postId);
    List<NewsPostGame> findByCategoryId(Long categoryId);
    void deleteByPostId(Long postId);
}
