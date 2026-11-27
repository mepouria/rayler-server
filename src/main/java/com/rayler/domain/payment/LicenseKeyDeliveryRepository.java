package com.rayler.domain.payment;
import org.springframework.data.jpa.repository.JpaRepository; import java.util.List;
public interface LicenseKeyDeliveryRepository extends JpaRepository<LicenseKeyDelivery,Long>{ List<LicenseKeyDelivery> findByOrderIdAndAccountId(Long orderId,Long accountId); boolean existsByOrderItemIdAndUnitIndex(Long orderItemId,int unitIndex); }
