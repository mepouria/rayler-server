package com.rayler.support;

import com.rayler.domain.support.*; import com.rayler.domain.user.User; import com.rayler.domain.user.UserRepository;
import com.rayler.exception.ForbiddenException; import com.rayler.exception.NotFoundException; import com.rayler.exception.ConflictException;
import com.rayler.media.MediaStorageService;
import org.springframework.data.domain.*; import org.springframework.stereotype.Service; import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import java.time.Instant; import java.util.*;

@Service
public class SupportService {
 private final SupportTicketRepository tickets; private final TicketMessageRepository messages; private final UserRepository users; private final MediaStorageService media; private final SupportTicketStreamService streams;
 public SupportService(SupportTicketRepository tickets,TicketMessageRepository messages,UserRepository users,MediaStorageService media,SupportTicketStreamService streams){this.tickets=tickets;this.messages=messages;this.users=users;this.media=media;this.streams=streams;}

 @Transactional public Map<String,Object> create(Long userId,Map<String,Object>b,MultipartFile attachment){
  String subject=req(b,"subject",140),body=req(b,"body",8000);
  if(body.length()<10)throw new IllegalArgumentException("ticket_message_too_short");
  String department=defaultValue(b.get("department"),"general");
  if(!Set.of("general","billing","technical","license","account","other").contains(department))throw new IllegalArgumentException("invalid_ticket_department");
  SupportTicket t=tickets.save(SupportTicket.builder().ownerUserId(userId).subject(subject).department(department).priority("normal").status("open").build());
  TicketMessage savedMessage = saveMessage(t.getId(),userId,false,body,attachment);
  t.setLastMessageAt(Instant.now());tickets.save(t);
  Map<String,Object> result = detail(t,userId,false);
  publishTicketChange(t, savedMessage);
  return result;
 }
 public Map<String,Object> mine(Long userId,int page,int size,String status,String q){
  Page<SupportTicket> p;
  boolean hasStatus=status!=null&&!status.isBlank();
  if(hasStatus&&q!=null&&!q.isBlank())p=tickets.findByOwnerUserIdAndStatusAndSubjectContainingIgnoreCase(userId,status,q,PageRequest.of(Math.max(0,page),Math.max(1,Math.min(size,50)),Sort.by(Sort.Direction.DESC,"lastMessageAt")));
  else if(hasStatus)p=tickets.findByOwnerUserIdAndStatus(userId,status,PageRequest.of(Math.max(0,page),Math.max(1,Math.min(size,50)),Sort.by(Sort.Direction.DESC,"lastMessageAt")));
  else p=tickets.findByOwnerUserId(userId,PageRequest.of(Math.max(0,page),Math.max(1,Math.min(size,50)),Sort.by(Sort.Direction.DESC,"lastMessageAt")));
  return page(p,false);
 }
 public Map<String,Object> adminList(String status,int page,int size,String q){
  Page<SupportTicket> p;
  boolean hasStatus=status!=null&&!status.isBlank();
  if(hasStatus&&q!=null&&!q.isBlank())p=tickets.findByStatusAndSubjectContainingIgnoreCase(status,q,PageRequest.of(Math.max(0,page),Math.max(1,Math.min(size,100)),Sort.by(Sort.Direction.DESC,"pinned","lastMessageAt")));
  else if(hasStatus)p=tickets.findByStatus(status,PageRequest.of(Math.max(0,page),Math.max(1,Math.min(size,100)),Sort.by(Sort.Direction.DESC,"pinned","lastMessageAt")));
  else p=tickets.findAll(PageRequest.of(Math.max(0,page),Math.max(1,Math.min(size,100)),Sort.by(Sort.Direction.DESC,"pinned","lastMessageAt")));
  return page(p,true);
 }
 @Transactional public Map<String,Object> detailForUser(String id,User actor){SupportTicket t=resolve(id);if(!actor.isAdmin()&&!t.getOwnerUserId().equals(actor.getUserId()))throw new ForbiddenException("ticket_access_denied");return detail(t,actor.getUserId(),actor.isAdmin());}
 @Transactional public Map<String,Object> reply(String id,User actor,String body,MultipartFile attachment){
  SupportTicket t=resolve(id);
  if(!actor.isAdmin()&&!t.getOwnerUserId().equals(actor.getUserId()))throw new ForbiddenException("ticket_access_denied");
  boolean hasAttachment=attachment!=null&&!attachment.isEmpty();
  String content=body==null?"":body.trim();
  if(content.length()<2&&!hasAttachment)throw new IllegalArgumentException("ticket_message_length_invalid");
  if(content.length()>8000)throw new IllegalArgumentException("ticket_message_length_invalid");
  if("closed".equals(t.getStatus())&&!actor.isAdmin())throw new ConflictException("ticket_closed");
  TicketMessage savedMessage = saveMessage(t.getId(),actor.getUserId(),actor.isAdmin(),content,attachment);
  t.setLastMessageAt(Instant.now());
  if(actor.isAdmin())t.setStatus("waiting_user");
  else if(!"closed".equals(t.getStatus()))t.setStatus("open");
  tickets.save(t);
  Map<String,Object> result = detail(t,actor.getUserId(),actor.isAdmin());
  publishTicketChange(t, savedMessage);
  return result;
 }
 @Transactional public Map<String,Object> changeStatus(String id,String status,Long adminId){if(status==null||!Set.of("open","in_progress","waiting_user","resolved","closed").contains(status))throw new IllegalArgumentException("invalid_ticket_status");SupportTicket t=resolve(id);t.setStatus(status);t.setAssignedAdminId(adminId);tickets.save(t);Map<String,Object> result=summary(t,true);streams.publish(t.getExternalId(),"ticket",result);return result;}
 @Transactional public Map<String,Object> changePin(String id,boolean pinned){SupportTicket t=resolve(id);t.setPinned(pinned);tickets.save(t);Map<String,Object> result=summary(t,true);streams.publish(t.getExternalId(),"ticket",result);return result;}
 /** Resolves the owner of a ticket so admins can fetch the user profile summary. */
 public Long ticketOwnerUserId(String id){return resolve(id).getOwnerUserId();}

 private TicketMessage saveMessage(Long ticketId,Long authorId,boolean staff,String body,MultipartFile attachment){
  TicketMessage.TicketMessageBuilder builder=TicketMessage.builder()
    .ticketId(ticketId).authorUserId(authorId).staffReply(staff)
    .body(body==null||body.isBlank()?" ":body);
  if(attachment!=null&&!attachment.isEmpty()){
   String path=media.storeAttachment(attachment,"ticket",authorId);
   builder.attachmentUrl(path)
     .attachmentName(attachment.getOriginalFilename()==null?"attachment":attachment.getOriginalFilename())
     .attachmentType(attachment.getContentType()==null?"":attachment.getContentType());
  }
  return messages.save(builder.build());
 }

 private void publishTicketChange(SupportTicket ticket, TicketMessage message) {
  streams.publish(ticket.getExternalId(), "message", messageMap(message));
  streams.publish(ticket.getExternalId(), "ticket", summary(ticket, true));
 }

 private SupportTicket resolve(String id){return tickets.findByExternalIdOrTicketNumber(id,id).orElseThrow(()->new NotFoundException("ticket_not_found"));}
 private Map<String,Object> page(Page<SupportTicket>p,boolean admin){return Map.of("items",p.getContent().stream().map(t->summary(t,admin)).toList(),"total",p.getTotalElements(),"page",p.getNumber(),"size",p.getSize());}
 private Map<String,Object> detail(SupportTicket t,Long viewer,boolean admin){Map<String,Object>m=summary(t,admin);m.put("messages",messages.findByTicketIdOrderByCreatedAtAsc(t.getId()).stream().map(this::messageMap).toList());return m;}
 private Map<String,Object> summary(SupportTicket t,boolean admin){User owner=users.findById(t.getOwnerUserId()).orElse(null);Map<String,Object>m=new LinkedHashMap<>();m.put("id",t.getExternalId());m.put("ticketNumber",t.getTicketNumber());m.put("subject",t.getSubject());m.put("department",t.getDepartment());m.put("priority",t.getPriority());m.put("status",t.getStatus());m.put("pinned",t.isPinned());m.put("createdAt",t.getCreatedAt()==null?null:t.getCreatedAt().toString());m.put("lastMessageAt",t.getLastMessageAt()==null?null:t.getLastMessageAt().toString());m.put("messageCount",messages.countByTicketId(t.getId()));m.put("owner",owner==null?null:Map.of("id",owner.getExternalId()==null?"":owner.getExternalId(),"username",owner.getUsername()==null?"":owner.getUsername(),"displayName",owner.getDisplayName()==null?"":owner.getDisplayName()));return m;}
 private Map<String,Object> messageMap(TicketMessage m){User u=users.findById(m.getAuthorUserId()).orElse(null);Map<String,Object>v=new LinkedHashMap<>();v.put("id",m.getExternalId());v.put("body",m.getBody());v.put("staffReply",m.isStaffReply());v.put("attachmentUrl",m.getAttachmentUrl());v.put("attachmentName",m.getAttachmentName());v.put("attachmentType",m.getAttachmentType());v.put("createdAt",m.getCreatedAt()==null?null:m.getCreatedAt().toString());v.put("author",u==null?"User":(u.getDisplayName()!=null?u.getDisplayName():u.getUsername()));v.put("avatarUrl",u==null?null:u.getAvatarUrl());return v;}
 private static String req(Map<String,Object>b,String k,int max){Object v=b.get(k);String s=v==null?null:String.valueOf(v).trim();if(s==null||s.isBlank())throw new IllegalArgumentException(k+"_required");if(s.length()>max)throw new IllegalArgumentException(k+"_too_long");return s;}private static String defaultValue(Object v,String d){return v==null?d:String.valueOf(v);}
}
