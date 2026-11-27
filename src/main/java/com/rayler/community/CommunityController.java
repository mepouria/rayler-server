package com.rayler.community;
import com.rayler.security.CurrentUser; import com.rayler.exception.ForbiddenException; import org.springframework.http.MediaType; import org.springframework.web.bind.annotation.*; import org.springframework.web.multipart.MultipartFile; import jakarta.servlet.http.HttpServletRequest; import java.util.*;
@RestController @RequestMapping("/v1/community")
public class CommunityController {
 private final CommunityService service; private final CommunityMediaService media; private final CurrentUser current;
 public CommunityController(CommunityService service,CommunityMediaService media,CurrentUser current){this.service=service;this.media=media;this.current=current;}
 private com.rayler.domain.user.User currentOrNull(){try{return current.requireUser();}catch(RuntimeException e){return null;}}
 private static boolean adminOf(com.rayler.domain.user.User u){return u!=null&&(u.isAdmin()||u.isSuperAdmin()||u.isOwner());}
 private String viewerKey(Long viewerId,HttpServletRequest request){
  if(viewerId!=null)return "u"+viewerId;
  return "ip"+(request==null?"":request.getRemoteAddr());
 }

 @GetMapping("/categories") public List<Map<String,Object>> categories(){return service.categories();}
 @GetMapping("/posting-info") public Map<String,Object> postingInfo(){return service.postingStatus(current.requireUserId());}
 @GetMapping("/threads") public Map<String,Object> list(@RequestParam(required=false)Long categoryId,@RequestParam(required=false)String q,@RequestParam(required=false,name="game")String gameSlug,@RequestParam(required=false,name="product")String productCode,@RequestParam(required=false)String author,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="15")int size,@RequestParam(defaultValue="latest")String sort,HttpServletRequest request){
  var viewer=currentOrNull();
  return service.list(categoryId,q,gameSlug,productCode,author,page,size,sort,viewer==null?null:viewer.getUserId(),adminOf(viewer));
 }
 @PostMapping("/threads") public Map<String,Object> create(@RequestBody Map<String,Object>b){var actor=current.requireUser();return service.create(actor.getUserId(),adminOf(actor),b);}
 @GetMapping("/my-threads") public Map<String,Object> myThreads(@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="15")int size){return service.mine(current.requireUserId(),page,size);}
 @GetMapping("/threads/{id}") public Map<String,Object> detail(@PathVariable String id,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="50")int size,HttpServletRequest request){
  var viewer=currentOrNull();
  return service.detail(id,page,size,viewer==null?null:viewer.getUserId(),adminOf(viewer),viewerKey(viewer==null?null:viewer.getUserId(),request));
 }
 @GetMapping("/threads/{id}/replies") public Map<String,Object> replies(@PathVariable String id,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="50")int size){var viewer=currentOrNull();return service.replies(id,page,size,viewer==null?null:viewer.getUserId(),adminOf(viewer));}
 @PostMapping("/threads/{id}/replies") public Map<String,Object> reply(@PathVariable String id,@RequestBody Map<String,Object>b){var actor=current.requireUser();return service.reply(id,actor.getUserId(),adminOf(actor),b);}
 @PostMapping("/threads/{id}/star") public Map<String,Object> star(@PathVariable String id){return service.toggleStar(id,current.requireUserId());}
 /** Author thread controls: lock/unlock the discussion (owner request 2026-11). */
 @PatchMapping("/threads/{id}") public Map<String,Object> updateThread(@PathVariable String id,@RequestBody Map<String,Object> b){var actor=current.requireUser();return service.updateThreadOwn(id,actor,b);}
 @DeleteMapping("/threads/{id}") public void delete(@PathVariable String id){service.deleteThread(id,current.requireUser());}
 @DeleteMapping("/replies/{id}") public void deleteReply(@PathVariable String id){service.deleteReply(id,current.requireUser());}

 /** Inline image upload for posts and replies. Returns a URL usable as markdown `![image](url)`. */
 @PostMapping(value="/media",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
 public Map<String,Object> upload(@RequestPart("file") MultipartFile file){var actor=current.requireUser();return Map.of("url",media.store(file,actor.getUserId()));}

 @GetMapping("/admin/threads") public Map<String,Object> adminThreads(@RequestParam(required=false)String status,@RequestParam(required=false)String q,@RequestParam(required=false,name="game")String gameSlug,@RequestParam(required=false)String author,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="50")int size){current.requireAdmin();return service.adminList(status,q,gameSlug,author,page,size);}
 @GetMapping("/admin/replies") public Map<String,Object> adminReplies(@RequestParam(required=false)String status,@RequestParam(required=false)String threadId,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="50")int size){current.requireAdmin();return service.adminReplies(status,threadId,page,size);}
 @GetMapping("/admin/thread-options") public List<Map<String,Object>> adminThreadOptions(@RequestParam(required=false)String q,@RequestParam(defaultValue="20")int limit){current.requireAdmin();return service.adminThreadOptions(q,limit);}
 @PatchMapping("/admin/threads/{id}") public Map<String,Object> moderate(@PathVariable String id,@RequestBody Map<String,Object>b){current.requireAdmin();service.moderateThread(id,b);return Map.of("ok",true);}
 @PatchMapping("/admin/replies/{id}") public Map<String,Object> moderateReply(@PathVariable String id,@RequestBody Map<String,Object>b){current.requireAdmin();service.moderateReply(id,b);return Map.of("ok",true);}
 @DeleteMapping("/admin/threads/{id}") public Map<String,Object> adminDelete(@PathVariable String id){current.requireAdmin();service.deleteThread(id,current.requireAdmin());return Map.of("ok",true);}
 @DeleteMapping("/admin/replies/{id}") public Map<String,Object> adminDeleteReply(@PathVariable String id){current.requireAdmin();service.deleteReply(id,current.requireAdmin());return Map.of("ok",true);}
 @GetMapping("/admin/categories") public Map<String,Object> adminCategories(){current.requireAdmin();return service.adminCategories();}
 @PostMapping("/admin/categories") public Map<String,Object> createCategory(@RequestBody Map<String,Object>b){current.requireAdmin();return service.createCategory(b);}
 @PatchMapping("/admin/categories/{id}") public Map<String,Object> updateCategory(@PathVariable Long id,@RequestBody Map<String,Object>b){current.requireAdmin();return service.updateCategory(id,b);}

 /** Effective posting permissions per user. Toggling admins/superusers requires superuser. */
 @GetMapping("/admin/permissions") public Map<String,Object> permissions(@RequestParam(required=false)String q,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="25")int size){current.requireAdmin();return service.permissionsList(q,page,size);}
 @PutMapping("/admin/permissions/{userId}") public Map<String,Object> setPermission(@PathVariable Long userId,@RequestBody Map<String,Object>b){var actor=current.requireUser();if(!adminOf(actor))throw new ForbiddenException("admin_required");boolean allowed=!b.containsKey("allowed")||Boolean.parseBoolean(String.valueOf(b.get("allowed")));return service.setPermission(actor,userId,allowed);}
}
