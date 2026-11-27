package com.rayler.domain.support;
import org.springframework.data.jpa.repository.Query; import org.springframework.data.repository.Repository; import org.springframework.data.repository.query.Param;
/** Read-only count projections for support admin user-profile summaries. */
public interface SupportUserProfileStatsRepository extends Repository<com.rayler.domain.payment.Order,Long>{
 @Query("select count(o) from Order o where o.accountId=:accountId") long countOrdersByAccountId(@Param("accountId") Long accountId);
 @Query("select count(l) from License l where l.ownerUserId=:userId") long countLicensesByUserId(@Param("userId") Long userId);
}
