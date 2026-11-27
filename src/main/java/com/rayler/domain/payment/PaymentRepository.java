package com.rayler.domain.payment;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;
import java.util.List;

public interface PaymentRepository extends JpaRepository<Payment,Long> {
    Optional<Payment> findFirstByProviderAndProviderAuthority(String provider, String authority);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.provider = :provider and p.providerAuthority = :authority")
    Optional<Payment> findFirstByProviderAndProviderAuthorityForUpdate(@Param("provider") String provider, @Param("authority") String authority);

    Optional<Payment> findFirstByOrderIdOrderByCreatedAtDesc(Long orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.orderId = :orderId order by p.createdAt desc")
    List<Payment> findByOrderIdForUpdate(@Param("orderId") Long orderId);

    List<Payment> findByOrderId(Long orderId);
}
