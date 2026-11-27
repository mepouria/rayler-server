package com.rayler.domain.payment;
import org.springframework.data.jpa.repository.JpaRepository; import java.util.List;
public interface OrderItemRepository extends JpaRepository<OrderItem,Long>{ List<OrderItem> findByOrderId(Long orderId); long countByProductId(Long productId); }
