package com.rayler.cart;
import com.rayler.security.CurrentUser; import org.springframework.web.bind.annotation.*; import java.util.Map;
@RestController @RequestMapping("/v1/cart")
public class CartController {
 private final CartService service; private final CurrentUser current;
 public CartController(CartService service,CurrentUser current){this.service=service;this.current=current;}
 @GetMapping public Map<String,Object> get(){return service.get(current.requireUserId());}
 @PostMapping("/items") public Map<String,Object> add(@RequestBody Map<String,Object>b){return service.add(current.requireUserId(),b);}
 @PatchMapping("/items/{id}") public Map<String,Object> quantity(@PathVariable String id,@RequestBody Map<String,Object>b){return service.setQuantity(current.requireUserId(),id,Integer.parseInt(String.valueOf(b.getOrDefault("quantity",1))));}
 @DeleteMapping("/items/{id}") public Map<String,Object> remove(@PathVariable String id){return service.remove(current.requireUserId(),id);}
 @DeleteMapping public Map<String,Object> clear(){return service.clear(current.requireUserId());}
 @PostMapping("/checkout") public Map<String,Object> checkout(@RequestBody(required=false)Map<String,String>b){
  Long userId=current.requireUserId();
  String provided=b==null?null:b.get("idempotencyKey");
  String key;
  if(provided!=null&&!provided.isBlank()){key=provided;}
  else{
    // Default key derives from the cart content, so the same cart stays
    // idempotent across retries while a changed cart starts a fresh order
    // (the old "cart-<userId>" default froze every future checkout to the
    // first abandoned order).
    key="cart-"+userId+"-"+Integer.toHexString(service.cartSignature(userId));
  }
  return service.checkout(userId,key);
}
}
