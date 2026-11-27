package com.rayler.domain.support;
import java.util.List;
public interface TicketMessageRepository extends org.springframework.data.jpa.repository.JpaRepository<TicketMessage,Long>{
 List<TicketMessage> findByTicketIdOrderByCreatedAtAsc(Long ticketId);
 long countByTicketId(Long ticketId);
}
