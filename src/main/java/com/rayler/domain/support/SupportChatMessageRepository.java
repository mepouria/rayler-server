package com.rayler.domain.support;
import java.util.List;
public interface SupportChatMessageRepository extends org.springframework.data.jpa.repository.JpaRepository<SupportChatMessage,Long>{
 List<SupportChatMessage> findTop200BySessionIdOrderByIdAsc(Long sessionId);
 List<SupportChatMessage> findBySessionIdAndIdGreaterThanOrderByIdAsc(Long sessionId,Long id);
 long countBySessionId(Long sessionId);
}
