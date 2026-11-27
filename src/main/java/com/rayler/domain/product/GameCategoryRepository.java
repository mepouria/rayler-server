package com.rayler.domain.product;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
public interface GameCategoryRepository extends JpaRepository<GameCategory, Long> {
    Optional<GameCategory> findBySlug(String slug);
    List<GameCategory> findByActiveTrueOrderBySortOrderAscNameEnAsc();
    List<GameCategory> findAllByOrderBySortOrderAscNameEnAsc();
}
