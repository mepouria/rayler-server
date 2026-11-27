package com.rayler.domain.gamification;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ModerationWordRepository extends JpaRepository<ModerationWord, Long> {

    List<ModerationWord> findAllByActiveTrue();

    boolean existsByWord(String word);
}
