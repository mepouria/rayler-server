package com.rayler.domain.support;
import org.springframework.data.domain.Page; import org.springframework.data.domain.Pageable;
public interface SupportTicketRepository extends org.springframework.data.jpa.repository.JpaRepository<SupportTicket,Long>{
 long countByStatus(String status);
 Page<SupportTicket> findByOwnerUserId(Long ownerUserId,Pageable pageable);
 Page<SupportTicket> findByStatus(String status,Pageable pageable);
 Page<SupportTicket> findByOwnerUserIdAndStatus(Long ownerUserId,String status,Pageable pageable);
 Page<SupportTicket> findByOwnerUserIdAndSubjectContainingIgnoreCase(Long ownerUserId,String subject,Pageable pageable);
 Page<SupportTicket> findByOwnerUserIdAndStatusAndSubjectContainingIgnoreCase(Long ownerUserId,String status,String subject,Pageable pageable);
 Page<SupportTicket> findBySubjectContainingIgnoreCase(String subject,Pageable pageable);
 Page<SupportTicket> findByStatusAndSubjectContainingIgnoreCase(String status,String subject,Pageable pageable);
 java.util.Optional<SupportTicket> findByExternalIdOrTicketNumber(String externalId,String ticketNumber);
 long countByOwnerUserId(Long ownerUserId);
}
