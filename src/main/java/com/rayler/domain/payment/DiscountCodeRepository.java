package com.rayler.domain.payment;
import java.util.Optional; import java.util.List;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
public interface DiscountCodeRepository extends org.springframework.data.jpa.repository.JpaRepository<DiscountCode,Long>{
 Optional<DiscountCode> findByCodeIgnoreCase(String code);
 List<DiscountCode> findAllByOrderByCreatedAtDesc();
 boolean existsByCodeIgnoreCase(String code);

 /**
  * Atomic one-shot redemption counter. The plain read-modify-write in
  * DiscountService.redeem allowed concurrent paid orders to exceed max_uses
  * (the counter was never the source of truth). This single conditional
  * UPDATE is race-free at the database level and returns whether the
  * redemption was accepted.
  */
 @Modifying
 @Query("UPDATE DiscountCode d SET d.usedCount = d.usedCount + 1 "
         + "WHERE d.id = :id AND d.active = true "
         + "AND (d.expiresAt IS NULL OR d.expiresAt > :now) "
         + "AND (d.maxUses IS NULL OR d.usedCount < d.maxUses)")
 int tryIncrementUsedCount(@Param("id") Long id, @Param("now") java.time.Instant now);

 /** Release a reservation when the corresponding payment is definitively cancelled. */
 @Modifying
 @Query("UPDATE DiscountCode d SET d.usedCount = d.usedCount - 1 WHERE d.id = :id AND d.usedCount > 0")
 int decrementUsedCount(@Param("id") Long id);
}
