package com.rayler.category;

import com.rayler.domain.product.GameCategory;
import com.rayler.domain.product.GameCategoryRepository;
import com.rayler.domain.product.ProductRepository;
import com.rayler.media.MediaStorageService;
import com.rayler.security.CurrentUser;
import com.rayler.admin.AdminAuditService;
import com.rayler.exception.ConflictException;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;

@RestController
public class GameCategoryController {
 private final GameCategoryRepository categories; private final ProductRepository products; private final CurrentUser current; private final MediaStorageService media; private final AdminAuditService audit;
 public GameCategoryController(GameCategoryRepository categories,ProductRepository products,CurrentUser current,MediaStorageService media,AdminAuditService audit){this.categories=categories;this.products=products;this.current=current;this.media=media;this.audit=audit;}
 @GetMapping("/v1/categories") public List<Map<String,Object>> publicList(){return categories.findByActiveTrueOrderBySortOrderAscNameEnAsc().stream().map(this::map).toList();}
 @GetMapping("/v1/admin/categories") public List<Map<String,Object>> adminList(){current.requireAdmin();return categories.findAllByOrderBySortOrderAscNameEnAsc().stream().map(this::map).toList();}
 @PostMapping("/v1/admin/categories") public Map<String,Object> create(@RequestBody Map<String,Object> b){var admin=current.requireAdmin();String slug=required(b,"slug");if(!slug.matches("[a-z0-9][a-z0-9-]{1,62}"))throw new IllegalArgumentException("invalid_category_slug");if(categories.findBySlug(slug).isPresent())throw new IllegalArgumentException("category_slug_exists");GameCategory c=GameCategory.builder().slug(slug).nameFa(required(b,"nameFa",100)).nameEn(required(b,"nameEn",100)).descriptionFa(limit(str(b.get("descriptionFa")),20,"descriptionFa")).descriptionEn(limit(str(b.get("descriptionEn")),20,"descriptionEn")).accentColor(color(str(b.get("accentColor")))).sortOrder(integer(b.get("sortOrder"),0)).active(bool(b.get("active"),true)).build();c=categories.save(c);audit.record(admin.getExternalId(),"game_category_created","game_category",c.getSlug(),Map.of());return map(c);}
 @PatchMapping("/v1/admin/categories/{id}") public Map<String,Object> update(@PathVariable Long id,@RequestBody Map<String,Object>b){var admin=current.requireAdmin();GameCategory c=categories.findById(id).orElseThrow(()->new IllegalArgumentException("category_not_found"));if(b.containsKey("nameFa"))c.setNameFa(required(b,"nameFa"));if(b.containsKey("nameEn"))c.setNameEn(required(b,"nameEn"));if(b.containsKey("descriptionFa"))c.setDescriptionFa(limit(str(b.get("descriptionFa")),20,"descriptionFa"));if(b.containsKey("descriptionEn"))c.setDescriptionEn(limit(str(b.get("descriptionEn")),20,"descriptionEn"));if(b.containsKey("accentColor"))c.setAccentColor(color(str(b.get("accentColor"))));if(b.containsKey("sortOrder"))c.setSortOrder(integer(b.get("sortOrder"),0));if(b.containsKey("active"))c.setActive(bool(b.get("active"),true));c=categories.save(c);audit.record(admin.getExternalId(),"game_category_updated","game_category",c.getSlug(),Map.of("fields",String.join(",",b.keySet())));return map(c);}
 @PostMapping(value="/v1/admin/categories/{id}/icon",consumes=MediaType.MULTIPART_FORM_DATA_VALUE) public Map<String,Object> icon(@PathVariable Long id,@RequestPart("file") MultipartFile file){
  var admin=current.requireAdmin();
  GameCategory c=categories.findById(id).orElseThrow(()->new IllegalArgumentException("category_not_found"));
  String old=c.getIconUrl();
  String uploaded=media.storeImage(file,"game");
  GameCategory saved;
  try { c.setIconUrl(uploaded); saved=categories.save(c); }
  catch(RuntimeException failure){media.deleteManaged(uploaded);throw failure;}
  media.deleteManaged(old);
  audit.record(admin.getExternalId(),"game_category_icon_uploaded","game_category",saved.getSlug(),Map.of());
  return map(saved);
 }
 @DeleteMapping("/v1/admin/categories/{id}") public Map<String,Object> delete(@PathVariable Long id){
  var admin=current.requireAdmin();
  GameCategory c=categories.findById(id).orElseThrow(()->new IllegalArgumentException("category_not_found"));
  if(products.existsByCategoryId(id))throw new ConflictException("category_has_products");
  String icon=c.getIconUrl();
  String slug=c.getSlug();
  categories.delete(c);
  categories.flush();
  media.deleteManaged(icon);
  audit.record(admin.getExternalId(),"game_category_deleted","game_category",slug,Map.of());
  return Map.of("ok",true);
 }
 private Map<String,Object> map(GameCategory c){Map<String,Object>m=new LinkedHashMap<>();m.put("id",c.getId());m.put("externalId",c.getExternalId());m.put("slug",c.getSlug());m.put("nameFa",c.getNameFa());m.put("nameEn",c.getNameEn());m.put("descriptionFa",c.getDescriptionFa());m.put("descriptionEn",c.getDescriptionEn());m.put("iconUrl",c.getIconUrl());m.put("accentColor",c.getAccentColor());m.put("active",c.isActive());m.put("sortOrder",c.getSortOrder());m.put("productCount",products.countByCategoryId(c.getId()));return m;}
 private static String required(Map<String,Object>b,String k){return required(b,k,100);}
 private static String required(Map<String,Object>b,String k,int max){String v=str(b.get(k));if(v==null||v.isBlank())throw new IllegalArgumentException(k+"_required");if(v.length()>max)throw new IllegalArgumentException(k+"_too_long");return v;}
 private static String str(Object o){return o==null?null:String.valueOf(o).trim();} private static int integer(Object o,int d){return o==null?d:Integer.parseInt(String.valueOf(o));} private static boolean bool(Object o,boolean d){return o==null?d:Boolean.parseBoolean(String.valueOf(o));}
 private static String limit(String value,int max,String field){if(value!=null&&value.length()>max)throw new IllegalArgumentException(field+"_too_long");return value;}
 private static String color(String s){if(s==null)return "#7385A6";if(!s.matches("#[0-9a-fA-F]{6}"))throw new IllegalArgumentException("invalid_accent_color");return s;}
}
