package com.rayler.support;
import com.rayler.security.CurrentUser;
import com.rayler.domain.user.UserRepository;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.MediaType;
import org.springframework.web.multipart.MultipartFile;
import java.util.Map;

@RestController
public class SupportController {
 private final SupportService service; private final LiveChatService chat; private final LiveChatStreamService streams; private final SupportTicketStreamService ticketStreams; private final CurrentUser current; private final UserRepository users;
 private final JsonMapper json = JsonMapper.builder().build();
 public SupportController(SupportService service,LiveChatService chat,LiveChatStreamService streams,SupportTicketStreamService ticketStreams,CurrentUser current,UserRepository users){this.service=service;this.chat=chat;this.streams=streams;this.ticketStreams=ticketStreams;this.current=current;this.users=users;}

 /** Creates a ticket. JSON body without attachment, or multipart with "file". */
 @PostMapping(value="/v1/support/tickets",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
 public Map<String,Object> createMultipart(@RequestPart("payload") byte[] payloadBytes,
                                           @RequestPart(value="file",required=false) MultipartFile file){
  // Accept JSON parts sent as application/json OR application/octet-stream by older web builds.
  // byte[] is intentionally used here so Spring does not need a JSON converter for the part's media type.
  try {
   @SuppressWarnings("unchecked") Map<String,Object> payload = json.readValue(payloadBytes, Map.class);
   if (payload == null) throw new IllegalArgumentException("invalid_ticket_payload");
   return service.create(current.requireUserId(),payload,file);
  } catch (tools.jackson.core.JacksonException ex) {
   throw new IllegalArgumentException("invalid_ticket_payload");
  }
 }
 @PostMapping(value="/v1/support/tickets",consumes=MediaType.APPLICATION_JSON_VALUE)
 public Map<String,Object> create(@RequestBody Map<String,Object>b){return service.create(current.requireUserId(),b,null);}

 @GetMapping("/v1/support/tickets") public Map<String,Object> mine(@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size,
  @RequestParam(required=false)String status,@RequestParam(required=false)String q){return service.mine(current.requireUserId(),page,size,status,q);}

 @GetMapping("/v1/support/tickets/{id}") public Map<String,Object> detail(@PathVariable String id){return service.detailForUser(id,current.requireUser());}
 @GetMapping(value="/v1/support/tickets/{id}/stream",produces=MediaType.TEXT_EVENT_STREAM_VALUE)
 public org.springframework.web.servlet.mvc.method.annotation.SseEmitter ticketStream(@PathVariable String id){service.detailForUser(id,current.requireUser());return ticketStreams.open(id);}

 @PostMapping(value="/v1/support/tickets/{id}/messages",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
 public Map<String,Object> replyMultipart(@PathVariable String id,
                                          @RequestParam(value="body",required=false) String body,
                                          @RequestPart(value="file",required=false) MultipartFile file){
  return service.reply(id,current.requireUser(),body,file);
 }
 @PostMapping(value="/v1/support/tickets/{id}/messages",consumes=MediaType.APPLICATION_JSON_VALUE)
 public Map<String,Object> reply(@PathVariable String id,@RequestBody Map<String,String>b){return service.reply(id,current.requireUser(),b.get("body"),null);}

 @GetMapping("/v1/admin/support/tickets") public Map<String,Object> adminList(@RequestParam(required=false)String status,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="50")int size,@RequestParam(required=false)String q){current.requireAdmin();return service.adminList(status,page,size,q);}
 @GetMapping("/v1/admin/support/tickets/{id}") public Map<String,Object> adminDetail(@PathVariable String id){return service.detailForUser(id,current.requireAdmin());}
 @GetMapping(value="/v1/admin/support/tickets/{id}/stream",produces=MediaType.TEXT_EVENT_STREAM_VALUE)
 public org.springframework.web.servlet.mvc.method.annotation.SseEmitter adminTicketStream(@PathVariable String id){service.detailForUser(id,current.requireAdmin());return ticketStreams.open(id);}
 @PostMapping(value="/v1/admin/support/tickets/{id}/messages",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
 public Map<String,Object> adminReplyMultipart(@PathVariable String id,
                                               @RequestParam(value="body",required=false) String body,
                                               @RequestPart(value="file",required=false) MultipartFile file){
  return service.reply(id,current.requireAdmin(),body,file);
 }
 @PostMapping(value="/v1/admin/support/tickets/{id}/messages",consumes=MediaType.APPLICATION_JSON_VALUE)
 public Map<String,Object> adminReply(@PathVariable String id,@RequestBody Map<String,String>b){return service.reply(id,current.requireAdmin(),b.get("body"),null);}
 @PatchMapping("/v1/admin/support/tickets/{id}") public Map<String,Object> changeStatus(@PathVariable String id,@RequestBody Map<String,String>b){var admin=current.requireAdmin();return service.changeStatus(id,b.get("status"),admin.getUserId());}
 @PatchMapping("/v1/admin/support/tickets/{id}/pin") public Map<String,Object> changePin(@PathVariable String id,@RequestBody Map<String,Object>b){current.requireAdmin();return service.changePin(id,Boolean.TRUE.equals(b.get("pinned")));}
 @GetMapping("/v1/admin/support/tickets/{id}/profile") public Map<String,Object> ticketOwnerProfile(@PathVariable String id){current.requireAdmin();return chat.userProfile(service.ticketOwnerUserId(id));}

 // ------------------------------------------------------------------
 // Live (online) support chat - polling based realtime
 // ------------------------------------------------------------------
 @PostMapping("/v1/support/chat") public Map<String,Object> openChat(){return chat.openSession(current.requireUserId());}
 @GetMapping("/v1/support/chat/agents") public Map<String,Object> onlineAgents(){
  current.requireUser();
  var ids=streams.connectedAdminIds().stream().limit(3).toList();
  var items=users.findAllById(ids).stream().map(user->{Map<String,Object> item=new java.util.LinkedHashMap<>();item.put("id",user.getExternalId());item.put("displayName",user.getDisplayName());item.put("username",user.getUsername());item.put("avatarUrl",user.getAvatarUrl());return item;}).toList();
  return Map.of("items",items,"count",items.size());
 }
 @GetMapping("/v1/support/chat/my") public Map<String,Object> myChat(){return chat.mySession(current.requireUserId());}
 @PostMapping("/v1/support/chat/messages") public Map<String,Object> send(@RequestParam(required=false)String body,
                                                                          @RequestPart(value="file",required=false)org.springframework.web.multipart.MultipartFile file){
  return chat.sendUserMessage(current.requireUserId(),body,file);
 }
 @GetMapping("/v1/support/chat/messages") public Map<String,Object> poll(@RequestParam(name="afterId",defaultValue="0")long afterId){return chat.pollUser(current.requireUserId(),afterId);}

 /** Realtime SSE stream: pushes new messages for the user's open chat instantly. */
 @GetMapping(value="/v1/support/chat/stream",produces=org.springframework.http.MediaType.TEXT_EVENT_STREAM_VALUE)
 public org.springframework.web.servlet.mvc.method.annotation.SseEmitter streamUser(){
  var user=current.requireUser();
  var session=chat.mySession(user.getUserId());
  Object existing=session==null?null:session.get("session");
  Long sessionId=null;
  if(existing instanceof Map<?,?> s&&s.get("id") instanceof Number n)sessionId=n.longValue();
  return streams.open(sessionId,LiveChatStreamService.Channel.USER,user.getUserId(),null);
 }

 @PostMapping("/v1/support/chat/close") public Map<String,Object> close(){return chat.closeByUser(current.requireUserId());}

 @GetMapping("/v1/admin/support/chat") public Map<String,Object> adminSessions(@RequestParam(required=false)String status,@RequestParam(required=false)String q){current.requireAdmin();return chat.adminSessions(status,q);}
 @GetMapping("/v1/admin/support/chat/{id}/messages") public Map<String,Object> adminPoll(@PathVariable Long id,@RequestParam(name="afterId",defaultValue="0")long afterId){current.requireAdmin();return chat.pollAdmin(id,afterId);}

 /** Realtime SSE stream for an admin watching one conversation. */
 @GetMapping(value="/v1/admin/support/chat/{id}/stream",produces=org.springframework.http.MediaType.TEXT_EVENT_STREAM_VALUE)
 public org.springframework.web.servlet.mvc.method.annotation.SseEmitter streamAdmin(@PathVariable Long id){
  var admin=current.requireAdmin();
  return streams.open(id,LiveChatStreamService.Channel.ADMIN,admin.getUserId(),id);
 }

 /** Realtime SSE stream for the admin sessions dashboard (list refresh events). */
 @GetMapping(value="/v1/admin/support/chat/stream",produces=org.springframework.http.MediaType.TEXT_EVENT_STREAM_VALUE)
 public org.springframework.web.servlet.mvc.method.annotation.SseEmitter streamAdminSessions(){
  var admin=current.requireAdmin();
  return streams.open(null,LiveChatStreamService.Channel.ADMIN,admin.getUserId(),null);
 }
 @PostMapping("/v1/admin/support/chat/{id}/messages") public Map<String,Object> adminSend(@PathVariable Long id,@RequestParam(required=false)String body,
                                                                                           @RequestPart(value="file",required=false)org.springframework.web.multipart.MultipartFile file){
  var admin=current.requireAdmin();return chat.sendAdminMessage(id,admin.getUserId(),body,file);
 }
 @PatchMapping("/v1/admin/support/chat/{id}") public Map<String,Object> adminClose(@PathVariable Long id,@RequestBody Map<String,String>b){current.requireAdmin();return chat.adminSetStatus(id,b.get("status"));}
 @PatchMapping("/v1/admin/support/chat/{id}/pin") public Map<String,Object> adminPin(@PathVariable Long id,@RequestBody Map<String,Object>b){current.requireAdmin();return chat.adminSetPinned(id,Boolean.TRUE.equals(b.get("pinned")));}
 @GetMapping("/v1/admin/support/chat/{id}/profile") public Map<String,Object> adminChatUserProfile(@PathVariable Long id){current.requireAdmin();return chat.adminSessionProfile(id);}
 @GetMapping("/v1/admin/support/chat/attachments/{messageId}") public org.springframework.http.ResponseEntity<byte[]> adminDownloadAttachment(@PathVariable Long messageId){current.requireAdmin();return chat.adminAttachment(messageId);}
}
