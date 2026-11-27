package com.rayler.domain.support;
import java.util.List; import java.util.Optional;
public interface SupportChatSessionRepository extends org.springframework.data.jpa.repository.JpaRepository<SupportChatSession,Long>{
 Optional<SupportChatSession> findFirstByAccountIdAndStatusOrderByCreatedAtDesc(Long accountId,String status);
 Optional<SupportChatSession> findFirstByAccountIdOrderByCreatedAtDesc(Long accountId);
 List<SupportChatSession> findByStatusOrderByLastMessageAtDesc(String status);
 List<SupportChatSession> findAllByOrderByLastMessageAtDesc();
 List<SupportChatSession> findByStatusOrderByPinnedDescLastMessageAtDesc(String status);
 List<SupportChatSession> findAllByOrderByPinnedDescLastMessageAtDesc();
 long countByStatus(String status);
}
