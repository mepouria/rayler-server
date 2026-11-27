package com.rayler.domain.community;
import org.springframework.data.domain.Page; import org.springframework.data.domain.Pageable; import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Collection; import java.util.List; import java.util.Optional;
public interface CommunityReplyRepository extends JpaRepository<CommunityReply,Long>{
 Page<CommunityReply> findByThreadIdAndStatusOrderByCreatedAtAsc(Long threadId,String status,Pageable pageable);
 Page<CommunityReply> findByThreadIdAndStatusInOrderByCreatedAtAsc(Long threadId,Collection<String> statuses,Pageable pageable);
 Page<CommunityReply> findByThreadIdAndStatus(Long threadId,String status,Pageable pageable);
 Page<CommunityReply> findByThreadId(Long threadId,Pageable pageable);
 long countByThreadIdAndStatus(Long threadId,String status);
 long countByThreadIdAndStatusIn(Long threadId,Collection<String> statuses);
 List<CommunityReply> findByThreadIdAndAuthorUserIdAndStatusOrderByCreatedAtAsc(Long threadId,Long authorUserId,String status);
 Page<CommunityReply> findByStatus(String status,Pageable pageable);
 long countByStatus(String status);
 long countByAuthorUserIdAndStatus(Long authorUserId, String status);
 java.util.Optional<CommunityReply> findByExternalId(String externalId);
}
