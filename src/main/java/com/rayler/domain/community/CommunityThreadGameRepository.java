package com.rayler.domain.community;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CommunityThreadGameRepository extends JpaRepository<CommunityThreadGame, Long> {
    List<CommunityThreadGame> findByThreadId(Long threadId);
    List<CommunityThreadGame> findByCategoryId(Long categoryId);
    void deleteByThreadId(Long threadId);
    boolean existsByThreadIdAndCategoryId(Long threadId, Long categoryId);
}
