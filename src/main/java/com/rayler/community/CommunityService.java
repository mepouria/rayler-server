package com.rayler.community;

import com.rayler.domain.community.*;
import com.rayler.domain.product.GameCategory;
import com.rayler.domain.product.GameCategoryRepository;
import com.rayler.domain.product.Product;
import com.rayler.domain.product.ProductRepository;
import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.exception.ForbiddenException;
import com.rayler.exception.ConflictException;
import com.rayler.exception.NotFoundException;
import com.rayler.gamification.ArenaService;
import com.rayler.settings.SettingsService;
import ir.mira.cache.Cache;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Community engine:
 *  - trust-tier posting policy (starter/buyer/veteran/legend/admin) with per-tier cooldowns
 *  - bad-sport users are blocked from threads, replies, Intel comments and product reviews
 *  - optional per-product threads: publishers must own the product and may post
 *    about a given product only once per lifetime (admins exempt)
 *  - optional multi-game tagging for search & filtering
 *  - GitHub-style stars on threads, awarded by trusted members (tier 3+)
 *  - admin-approved publishing queue for threads AND replies
 *  - view counter with per-viewer dedupe (Redis, 6h window)
 */
@Service
public class CommunityService {
 private final CommunityCategoryRepository categories; private final CommunityThreadRepository threads; private final CommunityReplyRepository replies; private final CommunityPermissionRepository permissions; private final UserRepository users; private final SettingsService settings;
 private final GameCategoryRepository gameCategories; private final CommunityThreadGameRepository threadGames; private final ProductRepository products; private final ContentStarRepository stars; private final ArenaService gamification; private final Cache cache; private final com.rayler.gamification.ProfanityGuard profanity;
 @PersistenceContext private EntityManager em;
 public CommunityService(CommunityCategoryRepository categories,CommunityThreadRepository threads,CommunityReplyRepository replies,CommunityPermissionRepository permissions,UserRepository users,SettingsService settings,GameCategoryRepository gameCategories,CommunityThreadGameRepository threadGames,ProductRepository products,ContentStarRepository stars,ArenaService gamification,Cache cache,com.rayler.gamification.ProfanityGuard profanity){this.categories=categories;this.threads=threads;this.replies=replies;this.permissions=permissions;this.users=users;this.settings=settings;this.gameCategories=gameCategories;this.threadGames=threadGames;this.products=products;this.stars=stars;this.gamification=gamification;this.cache=cache;this.profanity=profanity;}

 public List<Map<String,Object>> categories(){return categories.findByActiveTrueOrderBySortOrderAscNameEnAsc().stream().map(this::categoryMap).toList();}

 // ------------------------------------------------------------------
 // Public listing
 // ------------------------------------------------------------------

 /** Resolve a free-text "author/publisher" filter into matching user ids.
  *  Partial username/display-name match (top 20). Unknown names match nothing. */
 private List<Long> resolveAuthorIds(String author){
  if(author==null||author.isBlank())return null;
  List<Long> ids=users.searchByText(author.trim(),PageRequest.of(0,20)).getContent()
   .stream().map(User::getUserId).distinct().toList();
  return ids.isEmpty()?List.of(-1L):ids;
 }

 public Map<String,Object> list(Long categoryId,String q,String gameSlug,String productCode,String author,int page,int size,String sort,Long viewerId,boolean viewerAdmin){
  Long gameFilterId=resolveGameId(gameSlug);
  Long productFilterId=resolveProductId(productCode);
  String query=trim(q,100);
  List<Long> authorIds=resolveAuthorIds(author);
  Page<CommunityThread> result=threads.search(categoryId,query,gameFilterId,productFilterId,authorIds,PageRequest.of(Math.max(0,page),Math.max(1,Math.min(size,30))),sort);
  boolean unanswered="unanswered".equalsIgnoreCase(sort)||"no-reply".equalsIgnoreCase(sort);
  if(unanswered){
   // The repository already filters "no replies" inside the query (see search impl),
   // so no post-pagination filtering is needed here anymore.
  }
  List<CommunityThread> content=result.getContent();
  Map<Long,Map<String,Object>> gam=gamification.profiles(content.stream().map(CommunityThread::getAuthorUserId).toList());
  List<Map<String,Object>> items=content.stream().map(t->threadMap(t,gam)).toList();
  Map<String,Object> out=new LinkedHashMap<>();
  out.put("items",items);
  out.put("total",result.getTotalElements());
  out.put("page",result.getNumber());
  out.put("size",result.getSize());
  out.put("requireThreadApproval",settings.isOn(SettingsService.COMMUNITY_REQUIRE_THREAD_APPROVAL));
  if(viewerId!=null){
   User viewer=users.findById(viewerId).orElse(null);
   out.put("canPost",viewer!=null&&postingInfoFor(viewer).canPost());
   out.put("canStar",viewer!=null&&canStar(viewer));
  }else{out.put("canPost",false);out.put("canStar",false);}
  return out;
 }

 /** Thread creation with admin approval queue. Admins bypass moderation. */
 @Transactional public Map<String,Object> create(Long userId,boolean admin,Map<String,Object>b){
  User author=users.findById(userId).orElseThrow(()->new NotFoundException("user_not_found"));
  ensureNotBadSport(author);
  PostingInfo info=postingInfoFor(author);
  if(!info.canPost()){
   if(info.revoked())throw new ForbiddenException("community_posting_revoked");
   if(info.cooldownRemaining()>0)throw new ForbiddenException("community_cooldown_active");
   throw new ForbiddenException("community_purchase_required");
  }
  String title=required(b,"title",160),body=required(b,"body",12000);
  if(title.length()<8||body.length()<20)throw new IllegalArgumentException("thread_content_too_short");
  Long categoryId=longValue(b.get("categoryId"));
  CommunityCategory c=categories.findById(categoryId).filter(CommunityCategory::isActive).orElseThrow(()->new NotFoundException("community_category_not_found"));
  if("announcements".equals(c.getSlug())&&!admin)throw new ForbiddenException("announcement_admin_only");

  // Optional product assignment: only owners of the product (or admins) may
  // start a thread about it, and only once per product per lifetime.
  Product product=resolveRequestedProduct(b.get("productCode"));
  if(product!=null){
   if(!admin&&!hasPaidProduct(userId,product.getId()))throw new ForbiddenException("community_product_purchase_required");
   if(!admin&&threads.existsByAuthorUserIdAndProductIdAndStatusNot(userId,product.getId(),"hidden")){
    throw new ConflictException("community_product_thread_already_created");
   }
  }

  List<GameCategory> games=resolveRequestedGames(b.get("games"));

  // Publishers (non-admin content creators) are limited to 3 community threads per 24h.
  if(author.isPublisher()&&!admin){
   long recent=threads.countByAuthorUserIdAndCreatedAtAfter(userId,Instant.now().minus(Duration.ofHours(24)));
   if(recent>=3)throw new ForbiddenException("publisher_thread_limit");
  }
  profanity.scan(userId,title+"\n"+body,"گفتگوی کامیونیتی");
  boolean requireApproval=settings.isOn(SettingsService.COMMUNITY_REQUIRE_THREAD_APPROVAL);
  String status=admin||!requireApproval?"open":"pending_approval";
  CommunityThread t=threads.save(CommunityThread.builder().categoryId(c.getId()).authorUserId(userId).title(title).body(body).status(status).productId(product==null?null:product.getId()).build());
  for(GameCategory g:games)threadGames.save(CommunityThreadGame.builder().threadId(t.getId()).categoryId(g.getId()).build());
  gamification.onThreadCreated(userId,t.getExternalId());
  Map<String,Object>m=threadMap(t,gamification.profiles(List.of(userId)));
  m.put("pendingApproval","pending_approval".equals(status));
  return m;
 }

 @Transactional public Map<String,Object> detail(String externalId,int page,int size,Long viewerId,boolean viewerAdmin,String viewerKey){
  CommunityThread t=threads.findByExternalId(externalId).orElseThrow(()->new NotFoundException("thread_not_found"));
  boolean owner=viewerId!=null&&viewerId.equals(t.getAuthorUserId());
  if("hidden".equals(t.getStatus())&&!viewerAdmin&&!owner)throw new NotFoundException("thread_not_found");
  if("pending_approval".equals(t.getStatus())&&!viewerAdmin&&!owner)throw new NotFoundException("thread_not_found");
  countView(t,viewerKey);
  boolean seePending=viewerAdmin||owner;
  Pageable pg=PageRequest.of(Math.max(0,page),Math.max(1,Math.min(size,100)));
  Page<CommunityReply> data=seePending
    ?replies.findByThreadIdAndStatusInOrderByCreatedAtAsc(t.getId(),List.of("published","pending_approval"),pg)
    :replies.findByThreadIdAndStatusOrderByCreatedAtAsc(t.getId(),"published",pg);
  List<CommunityReply> replyRows=new ArrayList<>(data.getContent());
  if(!seePending&&viewerId!=null){
   for(CommunityReply r:replies.findByThreadIdAndAuthorUserIdAndStatusOrderByCreatedAtAsc(t.getId(),viewerId,"pending_approval")){
    if(replyRows.stream().noneMatch(x->x.getId().equals(r.getId())))replyRows.add(r);
   }
  }
  Map<Long,Map<String,Object>> replyGam=gamification.profiles(replyRows.stream().map(CommunityReply::getAuthorUserId).toList(),seePending);
  List<Map<String,Object>> replyItems=new ArrayList<>(replyRows.stream().map(r->replyMap(r,replyGam,seePending)).toList());
  long total;
  if(seePending){total=replies.countByThreadIdAndStatusIn(t.getId(),List.of("published","pending_approval"));}
  else{
   long ownPending=viewerId==null?0:replies.findByThreadIdAndAuthorUserIdAndStatusOrderByCreatedAtAsc(t.getId(),viewerId,"pending_approval").size();
   total=data.getTotalElements()+ownPending;
  }
  replyItems.sort(Comparator.comparing(x->String.valueOf(x.get("createdAt"))));
  Map<String,Object>m=threadMap(t,gamification.profiles(List.of(t.getAuthorUserId()),seePending),seePending);
  m.put("replies",replyItems);
  m.put("replyTotal",total);
  m.put("replyPage",data.getNumber());
  m.put("pendingApproval","pending_approval".equals(t.getStatus()));
  m.put("pendingReplyCount",replies.countByThreadIdAndStatus(t.getId(),"pending_approval"));
  if(viewerId!=null){
   User viewer=users.findById(viewerId).orElse(null);
   m.put("canPost",viewer!=null&&postingInfoFor(viewer).canPost());
   m.put("canStar",viewer!=null&&canStar(viewer));
   if(viewer!=null)m.put("starred",stars.existsByTargetTypeAndTargetIdAndUserId("community_thread",t.getExternalId(),viewerId));
  }
  return m;
 }

 public Map<String,Object> replies(String externalId,int page,int size,Long viewerId,boolean viewerAdmin){
  CommunityThread t=threads.findByExternalId(externalId).orElseThrow(()->new NotFoundException("thread_not_found"));
  boolean owner=viewerId!=null&&viewerId.equals(t.getAuthorUserId());
  if("hidden".equals(t.getStatus())&&!viewerAdmin&&!owner)throw new NotFoundException("thread_not_found");
  if("pending_approval".equals(t.getStatus())&&!viewerAdmin&&!owner)throw new NotFoundException("thread_not_found");
  boolean seePending=viewerAdmin||owner;
  Pageable pg=PageRequest.of(Math.max(0,page),Math.max(1,Math.min(size,100)));
  Page<CommunityReply> data=seePending
    ?replies.findByThreadIdAndStatusInOrderByCreatedAtAsc(t.getId(),List.of("published","pending_approval"),pg)
    :replies.findByThreadIdAndStatusOrderByCreatedAtAsc(t.getId(),"published",pg);
  Map<Long,Map<String,Object>> gam=gamification.profiles(data.getContent().stream().map(CommunityReply::getAuthorUserId).toList(),seePending);
  Map<String,Object> result=new LinkedHashMap<>();
  result.put("items",data.getContent().stream().map(r->replyMap(r,gam,seePending)).toList());
  result.put("total",seePending?replies.countByThreadIdAndStatusIn(t.getId(),List.of("published","pending_approval")):data.getTotalElements());
  result.put("page",data.getNumber());
  result.put("size",data.getSize());
  if(viewerId!=null)result.put("canPost",canPost(viewerId,viewerAdmin));
  return result;
 }

 @Transactional public Map<String,Object> reply(String externalId,Long userId,boolean admin,Map<String,Object>b){
  User author=users.findById(userId).orElseThrow(()->new NotFoundException("user_not_found"));
  ensureNotBadSport(author);
  CommunityThread t=threads.findByExternalId(externalId).orElseThrow(()->new NotFoundException("thread_not_found"));
  if("pending_approval".equals(t.getStatus())&&!admin)throw new ConflictException("thread_not_approved");
  if(!"open".equals(t.getStatus())&&!admin)throw new ConflictException("thread_locked");
  String body=required(b,"body",4000);
  if(body.length()<2)throw new IllegalArgumentException("reply_too_short");
  CommunityReply parent=null;
  Object parentRaw=b.get("parentReplyId");
  if(parentRaw!=null&& !String.valueOf(parentRaw).isBlank()&& !"null".equals(String.valueOf(parentRaw))){
   // Accepts both the internal numeric id and the external id the UI works with.
   String parentKey=String.valueOf(parentRaw).trim();
   try{parent=replies.findById(Long.valueOf(parentKey)).orElse(null);}catch(NumberFormatException notNumeric){parent=null;}
   if(parent==null)parent=replies.findByExternalId(parentKey).orElseThrow(()->new NotFoundException("reply_not_found"));
   if(!parent.getThreadId().equals(t.getId()))throw new IllegalArgumentException("invalid_parent_reply");
  }
  profanity.scan(userId,body,"پاسخ کامیونیتی");
  String status=admin?"published":"pending_approval";
  CommunityReply saved=replies.save(CommunityReply.builder().threadId(t.getId()).authorUserId(userId).parentReplyId(parent==null?null:parent.getId()).body(body).status(status).build());
  t.setUpdatedAt(Instant.now());
  threads.save(t);
  if("published".equals(status))gamification.onReplyPublished(userId,saved.getExternalId());
  Map<String,Object>m=replyMap(saved,gamification.profiles(List.of(userId),admin));
  m.put("pendingApproval","pending_approval".equals(status));
  return m;
 }

 // ------------------------------------------------------------------
 // Stars (GitHub-style, trusted members only)
 // ------------------------------------------------------------------

 @Transactional public Map<String,Object> toggleStar(String externalId,Long userId){
  User user=users.findById(userId).orElseThrow(()->new NotFoundException("user_not_found"));
  if(!canStar(user))throw new ForbiddenException("community_star_not_allowed");
  CommunityThread t=threads.findByExternalId(externalId).orElseThrow(()->new NotFoundException("thread_not_found"));
  // Nobody can star their own thread (owner request, 2026-11).
  if(t.getAuthorUserId()!=null&&t.getAuthorUserId().equals(userId))throw new ForbiddenException("cannot_star_own_content");
  String key=t.getExternalId();
  Optional<ContentStar> existing=stars.findByTargetTypeAndTargetIdAndUserId("community_thread",key,userId);
  boolean starred;
  if(existing.isPresent()){stars.delete(existing.get());t.setStarsCount(Math.max(0,t.getStarsCount()-1));starred=false;}
  else{stars.save(ContentStar.builder().targetType("community_thread").targetId(key).userId(userId).build());t.setStarsCount(t.getStarsCount()+1);starred=true;}
  threads.save(t);
  return Map.of("ok",true,"starred",starred,"stars",t.getStarsCount());
 }

 public boolean canStar(User user){
  if(user==null)return false;
  if(user.isAdmin()||user.isSuperAdmin()||user.isOwner())return true;
  if(com.rayler.gamification.ArenaService.isBadSportActive(user))return false;
  Map<String,Object> profile=gamification.profiles(List.of(user.getUserId())).get(user.getUserId());
  int tier=profile==null?0:(int) profile.getOrDefault("tier",0);
  return tier>=gamification.starTier();
 }

 // ------------------------------------------------------------------
 // Posting policy (tiers + cooldowns + per-product rules)
 // ------------------------------------------------------------------

 /** Posting eligibility snapshot for the composer UI. */
 public Map<String,Object> postingStatus(Long userId){
  User user=users.findById(userId).orElseThrow(()->new NotFoundException("user_not_found"));
  PostingInfo info=postingInfoFor(user);
  Map<String,Object> m=new LinkedHashMap<>();
  m.put("can_post",info.canPost());
  m.put("tier",info.tier());
  m.put("cooldown_seconds",info.cooldownRemaining());
  m.put("next_post_at",info.nextPostAt()==null?null:info.nextPostAt().toString());
  m.put("bad_sport",com.rayler.gamification.ArenaService.isBadSportActive(user));
  m.put("revoked",info.revoked());
  m.put("reason",info.canPost()?null:info.reason());
  m.put("can_star",canStar(user));
  m.put("star_tier",gamification.starTier());
  return m;
 }

 private record PostingInfo(boolean allowed,int tier,long cooldownRemaining,Instant nextPostAt,boolean revoked,String reason){
  boolean canPost(){return allowed;}
 }

 private PostingInfo postingInfoFor(User user){
  if(com.rayler.gamification.ArenaService.isBadSportActive(user))return new PostingInfo(false,0,0,null,false,"bad_sport");
  boolean admin=user.isAdmin()||user.isSuperAdmin()||user.isOwner();
  Optional<CommunityPermission> explicit=permissions.findByUserId(user.getUserId());
  if(explicit.isPresent()&&!explicit.get().isPostingAllowed())return new PostingInfo(false,0,0,null,true,"revoked");
  // Publishers are content creators: they bypass trust tiers entirely; their
  // only limit is the 3-threads-per-24h rule enforced in create().
  if(user.isPublisher()&&!admin)return new PostingInfo(true,2,0,null,false,null);
  Map<String,Object> profile=gamification.profiles(List.of(user.getUserId())).get(user.getUserId());
  long xp=profile==null?0:((Number)profile.getOrDefault("xp",0)).longValue();
  long purchases=profile==null?0:((Number)profile.getOrDefault("paid_purchases",0)).longValue();
  int tier=admin?5:gamification.tier(user,xp,purchases);
  if(explicit.isPresent()&&explicit.get().isPostingAllowed()&&!admin)tier=Math.max(tier,2);
  if(tier<=0)return new PostingInfo(false,0,0,null,false,"tier_required");
  long cooldown=gamification.cooldownSeconds(tier);
  if(cooldown<=0)return new PostingInfo(true,tier,0,null,false,null);
  CommunityThread last=threads.findFirstByAuthorUserIdAndStatusNotOrderByCreatedAtDesc(user.getUserId(),"hidden").orElse(null);
  if(last==null||last.getCreatedAt()==null)return new PostingInfo(true,tier,0,null,false,null);
  Instant readyAt=last.getCreatedAt().plusSeconds(cooldown);
  Instant now=Instant.now();
  if(readyAt.isAfter(now))return new PostingInfo(false,tier,Duration.between(now,readyAt).getSeconds(),readyAt,false,"cooldown");
  return new PostingInfo(true,tier,0,null,false,null);
 }

 private void ensureNotBadSport(User user){
  if(com.rayler.gamification.ArenaService.isBadSportActive(user))throw new ForbiddenException("bad_sport_restricted");
 }

 @Transactional public void deleteThread(String externalId,User actor){
  CommunityThread t=threads.findByExternalId(externalId).orElseThrow(()->new NotFoundException("thread_not_found"));
  if(!actor.isAdmin()&&!actor.isSuperAdmin()&&!actor.isOwner()&&!t.getAuthorUserId().equals(actor.getUserId()))throw new ForbiddenException("thread_access_denied");
  threads.delete(t);
 }
 @Transactional public void moderateThread(String externalId,Map<String,Object>b){
  CommunityThread t=threads.findByExternalId(externalId).orElseThrow(()->new NotFoundException("thread_not_found"));
  if(b.containsKey("status")){String s=String.valueOf(b.get("status"));if(!Set.of("open","locked","hidden","pending_approval").contains(s))throw new IllegalArgumentException("invalid_thread_status");t.setStatus(s);}
  if(b.containsKey("pinned"))t.setPinned(Boolean.parseBoolean(String.valueOf(b.get("pinned"))));
  threads.save(t);
 }

 /** Thread owner controls: the author can lock/unlock their own discussion
  *  (locked threads accept no new replies). Admins keep full moderation. */
 @Transactional public Map<String,Object> updateThreadOwn(String externalId,User actor,Map<String,Object>b){
  CommunityThread t=threads.findByExternalId(externalId).orElseThrow(()->new NotFoundException("thread_not_found"));
  boolean admin=actor.isAdmin()||actor.isSuperAdmin()||actor.isOwner();
  boolean owner=t.getAuthorUserId()!=null&&t.getAuthorUserId().equals(actor.getUserId());
  if(!admin&&!owner)throw new ForbiddenException("thread_access_denied");
  if(b.containsKey("status")){
   String s=String.valueOf(b.get("status"));
   Set<String> allowed=admin?Set.of("open","locked","hidden","pending_approval"):Set.of("open","locked");
   if(!allowed.contains(s))throw new IllegalArgumentException("invalid_thread_status");
   t.setStatus(s);
  }
  threads.save(t);
  Map<String,Object> m=new LinkedHashMap<>();m.put("ok",true);m.put("status",t.getStatus());
  return m;
 }
 @Transactional public void deleteReply(String externalId,User actor){
  CommunityReply r=resolveReply(externalId);
  if(!actor.isAdmin()&&!actor.isSuperAdmin()&&!actor.isOwner()&&!r.getAuthorUserId().equals(actor.getUserId()))throw new ForbiddenException("reply_access_denied");
  r.setStatus("hidden");replies.save(r);
 }
 @Transactional public void moderateReply(String externalId,Map<String,Object>b){
  CommunityReply r=resolveReply(externalId);
  if(b.containsKey("status")){String s=String.valueOf(b.get("status"));if(!Set.of("published","hidden","pending_approval").contains(s))throw new IllegalArgumentException("invalid_reply_status");r.setStatus(s);}
  replies.save(r);
 }

 // ------------------------------------------------------------------
 // Posting permissions (supervisor/admin managed)
 // ------------------------------------------------------------------

 /** Legacy helper kept for listing "canPost" flags. */
 public boolean canPost(Long userId,boolean admin){
  User user=users.findById(userId).orElse(null);
  return user!=null&&postingInfoFor(user).canPost();
 }

 /** User counts as a paying customer with at least one paid order or one non-trial license. */
 public boolean hasPaidPurchase(Long userId){
  Long orders=em.createQuery("select count(o.id) from com.rayler.domain.payment.Order o where o.accountId=:uid and o.status='paid'",Long.class).setParameter("uid",userId).getSingleResult();
  if(orders!=null&&orders>0)return true;
  Long licenses=em.createQuery("select count(l.id) from com.rayler.domain.license.License l where l.ownerUserId=:uid and l.source<>'trial'",Long.class).setParameter("uid",userId).getSingleResult();
  return licenses!=null&&licenses>0;
 }

 /** Paid ownership of a specific product (paid order item or a non-trial license for it). */
 public boolean hasPaidProduct(Long userId,Long productId){
  Long orderItems=em.createQuery("select count(i.id) from com.rayler.domain.payment.OrderItem i, com.rayler.domain.payment.Order o where i.orderId=o.id and o.accountId=:uid and o.status='paid' and i.productId=:pid",Long.class).setParameter("uid",userId).setParameter("pid",productId).getSingleResult();
  if(orderItems!=null&&orderItems>0)return true;
  Long licenses=em.createQuery("select count(l.id) from com.rayler.domain.license.License l where l.ownerUserId=:uid and l.productId=:pid and l.source<>'trial'",Long.class).setParameter("uid",userId).setParameter("pid",productId).getSingleResult();
  return licenses!=null&&licenses>0;
 }

 @Transactional public Map<String,Object> setPermission(User actor,Long targetUserId,boolean allowed){
  User target=users.findById(targetUserId).orElseThrow(()->new NotFoundException("user_not_found"));
  boolean targetAdmin=target.isAdmin()||target.isSuperAdmin()||target.isOwner();
  if(targetAdmin&&!actor.isSuperAdmin()&&!actor.isOwner())throw new ForbiddenException("superuser_required");
  CommunityPermission p=permissions.findByUserId(targetUserId).orElseGet(()->CommunityPermission.builder().userId(targetUserId).build());
  p.setPostingAllowed(allowed);p.setUpdatedBy(actor.getUserId());
  permissions.save(p);
  Map<String,Object> m=new LinkedHashMap<>();m.put("userId",target.getUserId());m.put("username",target.getUsername());m.put("displayName",target.getDisplayName()==null?target.getUsername():target.getDisplayName());m.put("avatarUrl",target.getAvatarUrl());m.put("admin",targetAdmin);m.put("superuser",target.isSuperAdmin()||target.isOwner());m.put("owner",target.isOwner());m.put("allowed",allowed);m.put("updatedAt",p.getUpdatedAt()==null?null:p.getUpdatedAt().toString());
  return m;
 }

 public Map<String,Object> permissionsList(String q,int page,int size){
  Page<User> result=users.searchAdminUsers(trim(q,100),null,PageRequest.of(Math.max(0,page),Math.max(1,Math.min(size,100))));
  List<Long> ids=result.getContent().stream().map(User::getUserId).toList();
  Map<Long,Map<String,Object>> gam=gamification.profiles(ids);
  Map<String,Object> out=new LinkedHashMap<>();
  out.put("items",result.getContent().stream().map(u->permissionMap(u,gam.get(u.getUserId()))).toList());
  out.put("total",result.getTotalElements());
  out.put("page",result.getNumber());
  out.put("size",result.getSize());
  return out;
 }
 private Map<String,Object> permissionMap(User u,Map<String,Object> gam){
  CommunityPermission p=permissions.findByUserId(u.getUserId()).orElse(null);
  boolean admin=u.isAdmin()||u.isSuperAdmin()||u.isOwner();
  boolean hasPurchase=u.isSuperAdmin()||admin||hasPaidPurchase(u.getUserId());
  boolean effective=p!=null?p.isPostingAllowed():(admin||hasPurchase);
  Map<String,Object>m=new LinkedHashMap<>();
  m.put("userId",u.getUserId());m.put("username",u.getUsername());m.put("displayName",u.getDisplayName()==null?u.getUsername():u.getDisplayName());
  m.put("avatarUrl",u.getAvatarUrl());m.put("email",u.getEmail());m.put("admin",admin);m.put("superuser",u.isSuperAdmin()||u.isOwner());m.put("owner",u.isOwner());
  m.put("hasPurchase",hasPurchase);m.put("explicit",p!=null);m.put("allowed",effective);m.put("updatedAt",p==null?null:p.getUpdatedAt().toString());
  if(gam!=null){m.put("tier",gam.getOrDefault("tier",0));m.put("level",gam.getOrDefault("level",1));m.put("xp",gam.getOrDefault("xp",0));}
  m.put("badSport",com.rayler.gamification.ArenaService.isBadSportActive(u));
  return m;
 }

 // ------------------------------------------------------------------
 // Admin queues
 // ------------------------------------------------------------------

 public Map<String,Object> adminList(String status,String q,String gameSlug,String author,int page,int size) {
  Long gameId=resolveGameId(gameSlug);
  String query=trim(q,100);
  List<Long> authorIds=resolveAuthorIds(author);
  Pageable pageable=PageRequest.of(Math.max(0,page),Math.max(1,Math.min(size,100)),Sort.by(Sort.Direction.DESC,"createdAt"));
  Page<CommunityThread> result=threads.adminSearch(status==null||status.isBlank()?null:status.trim(),query,gameId,authorIds,pageable);
  List<CommunityThread> content=result.getContent();
  Map<Long,Map<String,Object>> gam=gamification.profiles(content.stream().map(CommunityThread::getAuthorUserId).toList());
  Map<String,Object> out=new LinkedHashMap<>();
  out.put("items",content.stream().map(t->threadMap(t,gam)).toList());
  out.put("total",result.getTotalElements());
  out.put("page",result.getNumber());
  out.put("size",result.getSize());
  out.put("pendingCount",threads.countByStatus("pending_approval"));
  out.put("pendingReplyCount",replies.countByStatus("pending_approval"));
  return out;
 }

 public Map<String,Object> adminReplies(String status,String threadId,int page,int size) {
  Long threadDbId=null;
  if(threadId!=null&&!threadId.isBlank()){
   CommunityThread t=threads.findByExternalId(threadId.trim()).orElse(null);
   if(t==null){try{t=threads.findById(Long.valueOf(threadId.trim())).orElse(null);}catch(NumberFormatException ignored){}}
   if(t==null)throw new NotFoundException("thread_not_found");
   threadDbId=t.getId();
  }
  Pageable pageable=PageRequest.of(Math.max(0,page),Math.max(1,Math.min(size,100)),Sort.by(Sort.Direction.DESC,"createdAt"));
  Page<CommunityReply> result;
  if(threadDbId!=null&&status!=null&&!status.isBlank())result=replies.findByThreadIdAndStatus(threadDbId,status.trim(),pageable);
  else if(threadDbId!=null)result=replies.findByThreadId(threadDbId,pageable);
  else if(status!=null&&!status.isBlank())result=replies.findByStatus(status.trim(),pageable);
  else result=replies.findAll(pageable);
  Map<Long,Map<String,Object>> gam=gamification.profiles(result.getContent().stream().map(CommunityReply::getAuthorUserId).toList());
  Map<String,Object> out=new LinkedHashMap<>();
  out.put("items",result.getContent().stream().map(r->adminReplyMap(r,gam)).toList());
  out.put("total",result.getTotalElements());
  out.put("page",result.getNumber());
  out.put("size",result.getSize());
  out.put("pendingCount",replies.countByStatus("pending_approval"));
  return out;
 }

 /** Lightweight thread picker for the admin replies filter. */
 public List<Map<String,Object>> adminThreadOptions(String q,int limit){
  String query=trim(q,100);
  List<CommunityThread> rows=threads.search(
          null,
          query,
          null,
          null,
          null,
          PageRequest.of(0, Math.max(1, Math.min(limit, 50))),
          "latest"
  ).getContent();
  return rows.stream().map(t->{
   Map<String,Object> m=new LinkedHashMap<>();
   m.put("id",t.getExternalId());m.put("title",t.getTitle());m.put("status",t.getStatus());
   m.put("created_at",t.getCreatedAt()==null?null:t.getCreatedAt().toString());
   return m;
  }).toList();
 }

 /** Threads the current user authored (including ones still pending approval). */
 public Map<String,Object> mine(Long userId,int page,int size) {
  Page<CommunityThread> result=threads.findByAuthorUserIdOrderByCreatedAtDesc(userId,PageRequest.of(Math.max(0,page),Math.max(1,Math.min(size,30))));
  Map<Long,Map<String,Object>> gam=gamification.profiles(List.of(userId));
  Map<String,Object> out=new LinkedHashMap<>();
  out.put("items",result.getContent().stream().map(t->threadMap(t,gam)).toList());
  out.put("total",result.getTotalElements());
  out.put("page",result.getNumber());
  out.put("size",result.getSize());
  return out;
 }

 public Map<String,Object> adminCategories(){return Map.of("items",categories.findAll().stream().map(this::categoryMap).toList());}
 @Transactional public Map<String,Object> createCategory(Map<String,Object>b){
  String slug=required(b,"slug",64);
  if(!slug.matches("[a-z0-9][a-z0-9-]{1,62}"))throw new IllegalArgumentException("invalid_category_slug");
  CommunityCategory c=categories.save(CommunityCategory.builder().slug(slug).nameFa(required(b,"nameFa",100)).nameEn(required(b,"nameEn",100)).description(str(b.get("description"),500)).iconKey(str(b.get("iconKey"),40)).accentColor(str(b.get("accentColor"),24)).sortOrder(longValue(b.get("sortOrder"))==null?0:Math.toIntExact(longValue(b.get("sortOrder")))).active(true).build());
  return categoryMap(c);
 }
 @Transactional public Map<String,Object> updateCategory(Long id,Map<String,Object>b){
  CommunityCategory c=categories.findById(id).orElseThrow(()->new NotFoundException("community_category_not_found"));
  if(b.containsKey("nameFa"))c.setNameFa(required(b,"nameFa",100));
  if(b.containsKey("nameEn"))c.setNameEn(required(b,"nameEn",100));
  if(b.containsKey("description"))c.setDescription(str(b.get("description"),500));
  if(b.containsKey("iconKey"))c.setIconKey(str(b.get("iconKey"),40));
  if(b.containsKey("accentColor"))c.setAccentColor(str(b.get("accentColor"),24));
  if(b.containsKey("active"))c.setActive(Boolean.parseBoolean(String.valueOf(b.get("active"))));
  if(b.containsKey("sortOrder"))c.setSortOrder(longValue(b.get("sortOrder"))==null?0:Math.toIntExact(longValue(b.get("sortOrder"))));
  return categoryMap(categories.save(c));
 }

 // ------------------------------------------------------------------
 // Mapping helpers
 // ------------------------------------------------------------------

 private CommunityReply resolveReply(String x){try{return replies.findById(Long.valueOf(x)).orElseThrow(()->new NotFoundException("reply_not_found"));}catch(NumberFormatException e){return replies.findByExternalId(x).orElseThrow(()->new NotFoundException("reply_not_found"));}}
 private Map<String,Object> categoryMap(CommunityCategory c){Map<String,Object>m=new LinkedHashMap<>();m.put("id",c.getId());m.put("slug",c.getSlug());m.put("nameFa",c.getNameFa());m.put("nameEn",c.getNameEn());m.put("description",c.getDescription());m.put("iconKey",c.getIconKey());m.put("accentColor",c.getAccentColor());m.put("active",c.isActive());m.put("threadCount",threads.countByCategoryIdAndStatus(c.getId(),"open")+threads.countByCategoryIdAndStatus(c.getId(),"locked"));return m;}

 private Map<String,Object> gameMap(GameCategory g){Map<String,Object>m=new LinkedHashMap<>();m.put("slug",g.getSlug());m.put("nameFa",g.getNameFa());m.put("nameEn",g.getNameEn());m.put("iconUrl",g.getIconUrl());m.put("accentColor",g.getAccentColor());return m;}

 private Map<String,Object> threadMap(CommunityThread t,Map<Long,Map<String,Object>> gam){return threadMap(t,gam,false);}
 private Map<String,Object> threadMap(CommunityThread t,Map<Long,Map<String,Object>> gam,boolean includeHidden){
  User u=users.findById(t.getAuthorUserId()).orElse(null);
  CommunityCategory c=categories.findById(t.getCategoryId()).orElse(null);
  Map<String,Object>m=new LinkedHashMap<>();
  m.put("id",t.getExternalId());m.put("userId",t.getAuthorUserId());m.put("title",t.getTitle());m.put("body",t.getBody());
  m.put("status",t.getStatus());m.put("pinned",t.isPinned());m.put("views",t.getViewsCount());m.put("stars",t.getStarsCount());
  m.put("replyCount",replies.countByThreadIdAndStatus(t.getId(),"published"));
  m.put("createdAt",t.getCreatedAt()==null?null:t.getCreatedAt().toString());
  m.put("updatedAt",t.getUpdatedAt()==null?null:t.getUpdatedAt().toString());
  m.put("category",c==null?null:categoryMap(c));
  m.put("games",threadGames.findByThreadId(t.getId()).stream()
    .map(g->gameCategories.findById(g.getCategoryId()).orElse(null)).filter(Objects::nonNull).map(this::gameMap).toList());
  if(t.getProductId()!=null){
   products.findById(t.getProductId()).ifPresent(p->{
    Map<String,Object> pm=new LinkedHashMap<>();
    pm.put("code",p.getCode());pm.put("display_name",p.getDisplayName());pm.put("icon_url",p.getIconUrl());
    m.put("product",pm);
   });
  }
  m.put("author",userMap(u,gam==null?null:gam.get(t.getAuthorUserId()),includeHidden));
  return m;
 }
 private Map<String,Object> replyMap(CommunityReply r,Map<Long,Map<String,Object>> gam){
  return replyMap(r,gam,false);
 }
 private Map<String,Object> replyMap(CommunityReply r,Map<Long,Map<String,Object>> gam,boolean includeHidden){
  Map<String,Object>m=new LinkedHashMap<>();
  m.put("id",r.getExternalId());m.put("body",r.getBody());m.put("status",r.getStatus());m.put("parentReplyId",r.getParentReplyId());
  if(r.getParentReplyId()!=null){
   replies.findById(r.getParentReplyId()).ifPresent(parent->{
    m.put("parentReplyExternalId",parent.getExternalId());
    users.findById(parent.getAuthorUserId()).ifPresent(pa->{
     m.put("parentAuthor",pa.getUsername());
     m.put("parentAuthorDisplayName",pa.getDisplayName()==null?pa.getUsername():pa.getDisplayName());
    });
    String pb=parent.getBody()==null?"":parent.getBody();
    m.put("parentExcerpt",pb.length()>140?pb.substring(0,140)+"…":pb);
   });
  }
  m.put("createdAt",r.getCreatedAt()==null?"":r.getCreatedAt().toString());
  m.put("author",userMap(users.findById(r.getAuthorUserId()).orElse(null),gam==null?null:gam.get(r.getAuthorUserId()),includeHidden));
  return m;
 }
 private Map<String,Object> adminReplyMap(CommunityReply r,Map<Long,Map<String,Object>> gam){
  Map<String,Object>m=replyMap(r,gam);
  threads.findById(r.getThreadId()).ifPresent(t->{m.put("threadId",t.getExternalId());m.put("threadTitle",t.getTitle());});
  return m;
 }
 private Map<String,Object> userMap(User u,Map<String,Object> gam){return userMap(u,gam,false);}
 private Map<String,Object> userMap(User u,Map<String,Object> gam,boolean includeHidden){
  Map<String,Object>m=new LinkedHashMap<>();
  m.put("username",u==null?null:u.getUsername());
  m.put("displayName",u==null?"Rayler user":(u.getDisplayName()==null?u.getUsername():u.getDisplayName()));
  m.put("avatarUrl",u==null?null:u.getAvatarUrl());
  m.put("database_id",u==null?null:u.getUserId());
  m.put("equippedBadges",u==null||u.getEquippedBadges()==null||u.getEquippedBadges().isBlank()?List.of():Arrays.stream(u.getEquippedBadges().split(",")).map(String::trim).filter(v->!v.isBlank()).limit(3).toList());
  m.put("admin",u!=null&&(u.isAdmin()||u.isSuperAdmin()||u.isOwner()));
  m.put("superuser",u!=null&&(u.isSuperAdmin()||u.isOwner()));
  m.put("owner",u!=null&&u.isOwner());
  m.put("verified",u!=null&&u.isVerified());
  m.put("developer",u!=null&&u.isDeveloperTag());
  m.put("frameKey",u==null?null:(u.getFrameKey()==null?"":u.getFrameKey()));
  m.put("bannerKey",u==null?null:(u.getBannerKey()==null?"aurora":u.getBannerKey()));
  m.put("badSport",u!=null&&com.rayler.gamification.ArenaService.isBadSportActive(u));
  if(gam!=null&& !gam.containsKey("hidden")){
   if(gam.containsKey("level"))m.put("level",gam.get("level"));
   if(gam.containsKey("rank"))m.put("rank",gam.get("rank"));
   if(gam.containsKey("rank_index"))m.put("rankIndex",gam.get("rank_index"));
   if(gam.containsKey("rank_color"))m.put("rankColor",gam.get("rank_color"));
   if(gam.containsKey("tier"))m.put("tier",gam.get("tier"));
   if(gam.containsKey("badges"))m.put("gamificationBadges",gam.get("badges"));
  }else if(gam!=null&&gam.containsKey("hidden")&&includeHidden){
   // Admin view: privacy is respected for everyone else, but staff sees the numbers.
   m.put("hidden",true);
   if(gam.containsKey("level"))m.put("level",gam.get("level"));
   if(gam.containsKey("rank"))m.put("rank",gam.get("rank"));
   if(gam.containsKey("rank_index"))m.put("rankIndex",gam.get("rank_index"));
   if(gam.containsKey("tier"))m.put("tier",gam.get("tier"));
   if(gam.containsKey("badges"))m.put("gamificationBadges",gam.get("badges"));
  }
  return m;
 }

 // ------------------------------------------------------------------
 // Small helpers
 // ------------------------------------------------------------------

 private void countView(CommunityThread t,String viewerKey){
  if(viewerKey==null||viewerKey.isBlank())return;
  String dedupeKey="thread-view:"+t.getId()+":"+viewerKey;
  if(cache.putIfAbsent(dedupeKey,"1",Duration.ofHours(6))){
   threads.incrementViews(t.getId());
   t.setViewsCount(t.getViewsCount()+1);
  }
 }

 private Long resolveGameId(String slug){
  if(slug==null||slug.isBlank()||"all".equals(slug))return null;
  return gameCategories.findBySlug(slug.trim()).map(GameCategory::getId).orElse(null);
 }
 private Long resolveProductId(String code){
  if(code==null||code.isBlank()||"all".equals(code))return null;
  return products.findByCode(code.trim()).map(Product::getId).orElse(null);
 }
 private Product resolveRequestedProduct(Object raw){
  if(raw==null)return null;
  String code=String.valueOf(raw).trim();
  if(code.isEmpty()||"null".equals(code))return null;
  return products.findByCode(code).filter(p->"active".equals(p.getStatus())).orElseThrow(()->new NotFoundException("product_not_found"));
 }
 private List<GameCategory> resolveRequestedGames(Object raw){
  if(raw==null)return List.of();
  List<String> slugs=new ArrayList<>();
  if(raw instanceof Collection<?> values){for(Object v:values){String s=String.valueOf(v).trim();if(!s.isEmpty()&&!slugs.contains(s))slugs.add(s);}}
  else{for(String s:String.valueOf(raw).split(",")){s=s.trim();if(!s.isEmpty()&&!slugs.contains(s))slugs.add(s);}}
  if(slugs.isEmpty())return List.of();
  if(slugs.size()>5)throw new IllegalArgumentException("thread_games_limit");
  List<GameCategory> games=new ArrayList<>();
  for(String slug:slugs){
   GameCategory g=gameCategories.findBySlug(slug).filter(GameCategory::isActive).orElseThrow(()->new NotFoundException("game_not_found"));
   games.add(g);
  }
  return games;
 }

 private static String required(Map<String,Object>b,String k,int max){String s=str(b.get(k),max);if(s==null)throw new IllegalArgumentException(k+"_required");return s;}
 private static String str(Object x,int max){if(x==null)return null;String s=String.valueOf(x).trim();if(s.isEmpty())return null;if(s.length()>max)throw new IllegalArgumentException("field_too_long");return s;}
 private static Long longValue(Object o){return o==null?null:Long.valueOf(String.valueOf(o));}
 private static String trim(String x,int max){return x==null?null:x.trim().substring(0,Math.min(x.trim().length(),max));}
}
