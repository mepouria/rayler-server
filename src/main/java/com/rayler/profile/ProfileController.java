package com.rayler.profile;

import com.rayler.auth.service.AuthService;
import com.rayler.domain.license.DeviceFingerprintRepository;
import com.rayler.domain.license.LicenseActivationRepository;
import com.rayler.domain.license.LicenseMemberRepository;
import com.rayler.domain.license.LicenseRepository;
import com.rayler.domain.product.ProductRepository;
import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.gamification.ArenaService;
import com.rayler.media.MediaStorageService;
import com.rayler.security.CurrentUser;
import com.rayler.exception.ForbiddenException;
import com.rayler.exception.NotFoundException;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
public class ProfileController {
    private final UserRepository users; private final CurrentUser current; private final MediaStorageService media;
    private final AuthService authService;
    private final LicenseRepository licenses;
    private final LicenseMemberRepository licenseMembers;
    private final LicenseActivationRepository activations;
    private final DeviceFingerprintRepository devices;
    private final ProductRepository products;
    private final ArenaService gamification;

    public ProfileController(UserRepository users, CurrentUser current, MediaStorageService media,
                             AuthService authService, LicenseRepository licenses,
                             LicenseMemberRepository licenseMembers, LicenseActivationRepository activations,
                             DeviceFingerprintRepository devices, ProductRepository products,
                             ArenaService gamification) {
        this.users = users; this.current = current; this.media = media;
        this.authService = authService;
        this.licenses = licenses;
        this.licenseMembers = licenseMembers;
        this.activations = activations;
        this.devices = devices;
        this.products = products;
        this.gamification = gamification;
    }

    @GetMapping("/v1/profile/me") public Map<String,Object> me(){
        User u=current.requireUser();
        Map<String,Object> result = map(u, true);
        result.put("isPublisher", u.isPublisher());
        result.put("verified", u.isVerified());
        result.put("developer", u.isDeveloperTag());
        result.put("characterKey", u.getCharacterKey() == null ? "" : u.getCharacterKey());
        result.put("frameKey", u.getFrameKey() == null ? "" : u.getFrameKey());
        // Staff pick any banner regardless of level.
        boolean staff=u.isAdmin()||u.isSuperAdmin()||u.isOwner();
        Map<String,Object> catalog=gamification.bannerCatalog(
                staff?10_000_000L:((Number) result.getOrDefault("xp", 0)).longValue());
        if(staff)catalog.put("staff_unlock",true);
        result.put("banner_catalog", catalog);
        return result;
    }

    @PatchMapping("/v1/profile/me") public Map<String,Object> update(@RequestBody Map<String,Object> body){
        User u=current.requireUser();
        if(body.containsKey("displayName")){String v=str(body.get("displayName"));if(v!=null&&v.length()>80)throw new IllegalArgumentException("display_name_too_long");u.setDisplayName(v);}
        if(body.containsKey("bio")){String v=str(body.get("bio"));if(v!=null&&v.length()>500)throw new IllegalArgumentException("bio_too_long");u.setBio(v);}
        if(body.containsKey("location")){String v=str(body.get("location"));if(v!=null&&v.length()>100)throw new IllegalArgumentException("location_too_long");u.setLocation(v);}
        // The personal website field was removed on purpose: profiles must not
        // become free advertising space. Old values are cleared on any update.
        if(body.containsKey("websiteUrl")||body.containsKey("removeWebsite")){u.setWebsiteUrl(null);}
        if(body.containsKey("visibility")){String v=str(body.get("visibility"));if(!"public".equals(v)&&!"private".equals(v))throw new IllegalArgumentException("invalid_profile_visibility");u.setProfileVisibility(v);}
        if(body.containsKey("gamificationVisible")){u.setGamificationVisible(Boolean.parseBoolean(String.valueOf(body.get("gamificationVisible"))));}
        if(body.containsKey("communityPostsPublic")){u.setCommunityPostsPublic(Boolean.parseBoolean(String.valueOf(body.get("communityPostsPublic"))));}
        // Full profile self-customization: the user decides which identity
        // sections are visible to others (level/rank, badges, cosmetics,
        // moderation status, activity...). Stored as a JSON map.
        if(body.containsKey("preferences")){
            Object prefs=body.get("preferences");
            if(prefs==null){u.setProfilePrefsJson(null);}
            else{
                @SuppressWarnings("unchecked")
                Map<String,Object> incoming=(Map<String,Object>)prefs;
                java.util.LinkedHashMap<String,Boolean> clean=new java.util.LinkedHashMap<>();
                for(String key:PREFERENCE_KEYS){
                    Object raw=incoming.get(key);
                    clean.put(key,raw==null||Boolean.parseBoolean(String.valueOf(raw)));
                }
                try{
                    u.setProfilePrefsJson(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(clean));
                }catch(Exception ignored){/* never block profile save on prefs */}
            }
        }
        return map(users.save(u),true);
    }

    // ------------------------------------------------------------------
    // Profile banner (unlockable catalog + gated custom upload)
    // ------------------------------------------------------------------

    /** Select one of the unlocked banners (key from the catalog) or "custom". Staff bypass level locks. */
    @PostMapping("/v1/profile/banner") public Map<String,Object> selectBanner(@RequestBody Map<String,Object> body){
        User u=current.requireUser();
        String key=str(body.get("bannerKey"));
        if(key==null)throw new IllegalArgumentException("banner_key_required");
        boolean staff=u.isAdmin()||u.isSuperAdmin()||u.isOwner();
        Map<String,Object> profile=gamification.profile(u.getUserId());
        long level=staff?Long.MAX_VALUE:((Number)profile.getOrDefault("level",1)).longValue();
        if("custom".equals(key)){
            if(level<gamification.customBannerLevel()||u.getBannerUrl()==null)
                throw new ForbiddenException("banner_custom_locked");
            u.setBannerKey("custom");
        }else{
            Integer required=ArenaService.BANNERS.get(key);
            if(required==null)throw new IllegalArgumentException("banner_key_invalid");
            if(level<required)throw new ForbiddenException("banner_locked");
            u.setBannerKey(key);
        }
        users.save(u);
        Map<String,Object> response=new LinkedHashMap<>();
        response.put("bannerKey",u.getBannerKey());
        response.put("bannerUrl",u.getBannerUrl()); // nullable for preset banners (Map.of would NPE)
        return response;
    }

    /** Custom banner upload - staff bypass the level gate. */
    @PostMapping(value="/v1/profile/banner/upload",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String,Object> uploadBanner(@RequestPart("file") MultipartFile file){
        User u=current.requireUser();
        boolean staff=u.isAdmin()||u.isSuperAdmin()||u.isOwner();
        if(!staff){
            Map<String,Object> profile=gamification.profile(u.getUserId());
            long level=((Number)profile.getOrDefault("level",1)).longValue();
            if(level<gamification.customBannerLevel())throw new ForbiddenException("banner_custom_locked");
        }
        String previous=u.getBannerUrl();
        String path=media.storeImage(file,"banner",u.getUserId());
        try{
            u.setBannerUrl(path);
            u.setBannerKey("custom");
            users.save(u);
        }catch(RuntimeException failure){
            media.deleteManaged(path);
            throw failure;
        }
        media.deleteManaged(previous);
        return Map.of("bannerKey","custom","bannerUrl",path);
    }

    @PostMapping(value="/v1/profile/avatar",consumes=MediaType.MULTIPART_FORM_DATA_VALUE) public Map<String,Object> avatar(@RequestPart("file") MultipartFile file){
        User u=current.requireUser();
        String previous=u.getAvatarUrl();
        String path=media.storeImage(file,"avatar",u.getUserId());
        try {
            u.setAvatarUrl(path);
            users.save(u);
        } catch (RuntimeException failure) {
            media.deleteManaged(path);
            throw failure;
        }
        media.deleteManaged(previous);
        return Map.of("avatarUrl",path);
    }
    @DeleteMapping("/v1/profile/avatar") public Map<String,Object> removeAvatar(){
        User u=current.requireUser();
        String previous=u.getAvatarUrl();
        u.setAvatarUrl(null);
        users.save(u);
        media.deleteManaged(previous);
        return Map.of("ok",true);
    }

    /** Step 1: sends a verification code to the new email (OTP via configured email channel). */
    @PostMapping("/v1/profile/email/change-request")
    public Map<String,Object> requestEmailChange(@RequestBody Map<String,Object> body){
        return authService.sendEmailChangeCode(current.requireUserId(), body==null?null:String.valueOf(body.get("email")));
    }

    /** Step 2: confirms the code and stores the verified email on the account. */
    @PostMapping("/v1/profile/email/change-confirm")
    public Map<String,Object> confirmEmailChange(@RequestBody Map<String,Object> body){
        String code = body == null || body.get("code") == null ? null : String.valueOf(body.get("code"));
        return authService.confirmEmailChange(current.requireUserId(), code);
    }

    /**
     * Every hardware device (hwid) the account has ever been used on, across all
     * licenses the account owns or is a member of. HWID is the primary key for
     * license usage, so users get full visibility here.
     */
    @GetMapping("/v1/profile/me/hwids")
    public Map<String,Object> myDevices(){
        Long userId = current.requireUserId();
        Set<Long> licenseIds = new LinkedHashSet<>();
        licenses.findByOwnerUserIdOrderByCreatedAtDesc(userId).forEach(l -> licenseIds.add(l.getId()));
        licenseMembers.findByUserIdAndStatus(userId, "active").forEach(m -> licenseIds.add(m.getLicenseId()));

        record Row(Long deviceId, String machineName, String osVersion, String clientVersion,
                   Instant lastSeenAt, boolean active, Long licenseId, Long productId) {}
        Map<Long, Row> byDevice = new LinkedHashMap<>();
        List<Map<String,Object>> items = new ArrayList<>();
        for (Long licenseId : licenseIds) {
            for (var activation : activations.findByLicenseId(licenseId)) {
                if (activation.getMemberUserId() == null || !activation.getMemberUserId().equals(userId)) continue;
                Long deviceId = activation.getDeviceId();
                Row row = byDevice.get(deviceId);
                boolean active = "active".equals(activation.getStatus());
                Instant lastSeen = activation.getLastSeenAt() == null ? activation.getActivatedAt() : activation.getLastSeenAt();
                if (row == null) {
                    byDevice.put(deviceId, new Row(deviceId, activation.getMachineName(), activation.getOsVersion(),
                            activation.getClientVersion(), lastSeen, active, licenseId, null));
                } else if (active && !row.active()) {
                    byDevice.put(deviceId, new Row(deviceId, activation.getMachineName(), activation.getOsVersion(),
                            activation.getClientVersion(), lastSeen, true, licenseId, null));
                } else if (lastSeen != null && (row.lastSeenAt() == null || lastSeen.isAfter(row.lastSeenAt()))) {
                    byDevice.put(deviceId, new Row(deviceId, activation.getMachineName(), activation.getOsVersion(),
                            activation.getClientVersion(), lastSeen, row.active(), licenseId, null));
                }
            }
        }
        for (Row row : byDevice.values()) {
            var device = devices.findById(row.deviceId()).orElse(null);
            Map<String,Object> item = new LinkedHashMap<>();
            item.put("device_id", device == null ? String.valueOf(row.deviceId())
                    : (device.getExternalId() == null || device.getExternalId().isBlank() ? String.valueOf(row.deviceId()) : device.getExternalId()));
            item.put("hwid", device == null ? null : device.getFingerprintHash());
            item.put("machine_name", row.machineName());
            item.put("os_version", row.osVersion());
            item.put("client_version", row.clientVersion());
            item.put("is_active", row.active());
            item.put("last_seen_at", row.lastSeenAt() == null ? null : row.lastSeenAt().toString());
            item.put("first_seen_at", device == null || device.getFirstSeenAt() == null ? null : device.getFirstSeenAt().toString());
            items.add(item);
        }
        items.sort((a,b) -> {
            Object x = a.get("last_seen_at"); Object y = b.get("last_seen_at");
            if (x == null) return 1; if (y == null) return -1;
            return String.valueOf(y).compareTo(String.valueOf(x));
        });
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("total", items.size());
        result.put("active_count", items.stream().filter(i -> Boolean.TRUE.equals(i.get("is_active"))).count());
        return result;
    }

    @GetMapping("/v1/profiles/{username}") public Map<String,Object> publicProfile(@PathVariable String username){
        User u=users.findByUsername(username).orElseThrow(()->new NotFoundException("profile_not_found"));
        Long viewerId=currentIdOrNull();
        boolean self=u.getUserId().equals(viewerId);
        if("private".equals(u.getProfileVisibility())&&!self)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
        Map<String,Object> result=map(u,false);
        // Public role flags (role chips are public identity, same as on community posts).
        result.put("isAdmin",u.isAdmin());
        result.put("isSuperuser",u.isSuperAdmin());
        result.put("isOwner",u.isOwner());
        // Public gamification (level / rank / xp / badges) unless the user hid it.
        Map<String,Object> gam=gamification.profile(u.getUserId());
        boolean showGamification=self||u.isGamificationVisible();
        result.put("gamificationHidden",!showGamification);
        if(showGamification&&!gam.containsKey("hidden")){
            result.put("level",gam.get("level"));
            result.put("rank",gam.get("rank"));
            result.put("rank_index",gam.get("rank_index"));
            result.put("rank_key",gam.get("rank_key"));
            result.put("rank_color",gam.get("rank_color"));
            result.put("rank_points",gam.get("rank_points"));
            result.put("xp",gam.get("xp"));
            result.put("tier",gam.get("tier"));
            result.put("badges",gam.get("badges"));
        }
        // Public identity tags (publisher stays hidden by design).
        result.put("verified",u.isVerified());
        result.put("developer",u.isDeveloperTag());
        // Self-customization: public payload honours the user's own choices.
        java.util.Map<String,Boolean> prefs=parsePrefs(u);
        result.put("preferences",prefs);
        // Customization is public cosmetic identity (banner already in map).
        result.put("characterKey",u.getCharacterKey()==null?"":u.getCharacterKey());
        result.put("frameKey",u.getFrameKey()==null?"":u.getFrameKey());
        result.put("banned","banned".equals(u.getStatus()));
        if(result.containsKey("status")==false)result.put("status",u.getStatus());
        if(Boolean.TRUE.equals(prefs.get("show_bad_sport"))){
            result.put("badSport",com.rayler.gamification.ArenaService.isBadSportActive(u));
            result.put("badSportUntil",u.getBadSportUntil()==null?null:u.getBadSportUntil().toString());
        }
        // Admin extras: viewing admins get moderation context.
        if(viewerId!=null&&!self){
            User viewer=users.findById(viewerId).orElse(null);
            if(viewer!=null&&(viewer.isAdmin()||viewer.isSuperAdmin()||viewer.isOwner())){
                result.put("admin_view", adminView(u, viewer));;
            }
        }
        return result;
    }
    private Long currentIdOrNull(){try{return current.requireUserId();}catch(RuntimeException e){return null;}}
    private static String str(Object v){if(v==null)return null;String x=String.valueOf(v).trim();return x.isEmpty()?null:x;}

    /** Profile section visibility keys (all default to true when absent). */
    public static final java.util.List<String> PREFERENCE_KEYS=java.util.List.of(
            "show_level","show_rank","show_badges","show_character","show_frame",
            "show_bad_sport","show_warnings","show_activity","show_comments",
            "show_threads","show_reviews","show_licenses","show_xp_toast"
    );

    /** Parse stored prefs (missing/null keys default to true = visible). */
    public static java.util.Map<String,Boolean> parsePrefs(User u){
        java.util.Map<String,Boolean> result=new java.util.LinkedHashMap<>();
        for(String key:PREFERENCE_KEYS)result.put(key,true);
        String json=u.getProfilePrefsJson();
        if(json!=null&&!json.isBlank()){
            try{
                com.fasterxml.jackson.databind.JsonNode node=new com.fasterxml.jackson.databind.ObjectMapper().readTree(json);
                node.fieldNames().forEachRemaining(key->{
                    if(PREFERENCE_KEYS.contains(key))result.put(key,node.path(key).asBoolean(true));
                });
            }catch(Exception ignored){/* fall back to defaults */}
        }
        return result;
    }
    private static Map<String,Object> map(User u,boolean privateView){
        Map<String,Object> m=new LinkedHashMap<>();
        m.put("username",u.getUsername());
        m.put("displayName",u.getDisplayName());
        m.put("avatarUrl",u.getAvatarUrl());
        m.put("bio",u.getBio());
        m.put("location",u.getLocation());
        m.put("visibility",u.getProfileVisibility());
        m.put("gamificationVisible",u.isGamificationVisible());
        m.put("bannerKey",u.getBannerKey()==null?"aurora":u.getBannerKey());
        m.put("bannerUrl",u.getBannerUrl());
        m.put("createdAt",u.getCreatedAt()==null?null:u.getCreatedAt().toString());
        m.put("equippedBadges",u.getEquippedBadges()==null||u.getEquippedBadges().isBlank()?List.of():java.util.Arrays.stream(u.getEquippedBadges().split(",")).map(String::trim).filter(v->!v.isBlank()).limit(2).toList());
        m.put("admin",privateView&&(u.isAdmin()||u.isSuperAdmin()||u.isOwner()));
        m.put("isSuperuser",privateView&&(u.isSuperAdmin()||u.isOwner()));
        m.put("isOwner",privateView&&u.isOwner());
        if(privateView){
            m.put("email",u.getEmail());
            m.put("phone",u.getPhone());
            m.put("status",u.getStatus());
            m.put("emailVerified",u.getEmailVerifiedAt()!=null);
            m.put("phoneVerified",u.getPhoneVerifiedAt()!=null);
            m.put("twoFactorEnabled",u.getTwoFactorChannel()!=null&&!"none".equals(u.getTwoFactorChannel()));
            m.put("twoFactorChannel",u.getTwoFactorChannel()==null?"none":u.getTwoFactorChannel());
            m.put("securityLevel",u.getTwoFactorChannel()!=null&&!"none".equals(u.getTwoFactorChannel())?"high":"low");
        }
        return m;
    }

    private static Map<String,Object> adminView(User u, User viewer) {
        Map<String,Object> m = new LinkedHashMap<>();
        m.put("email", u.getEmail());
        m.put("phone", u.getPhone());
        m.put("status", u.getStatus());
        m.put("banReason", u.getBanReason());
        m.put("bannedUntil", u.getBannedUntil() == null ? null : u.getBannedUntil().toString());
        m.put("badSport", u.isBadSport());
        m.put("badSportReason", u.getBadSportReason());
        m.put("isAdmin", u.isAdmin());
        m.put("isSuperuser", u.isSuperAdmin());
        m.put("isOwner", u.isOwner());
        m.put("canManage", viewer.isOwner() || viewer.isSuperAdmin() || (!u.isAdmin() && !u.isSuperAdmin() && !u.isOwner()));
        return m;
    }
}
