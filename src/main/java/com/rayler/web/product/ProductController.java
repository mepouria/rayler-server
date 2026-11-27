package com.rayler.web.product;

import com.rayler.product.ProductService;
import com.rayler.security.CurrentUser;
import com.rayler.util.BaseResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1/products")
public class ProductController {

    private final ProductService products;
    private final CurrentUser currentUser;

    public ProductController(ProductService products, CurrentUser currentUser) {
        this.products = products;
        this.currentUser = currentUser;
    }

    /**
     * Server-side search + filters + pagination for the public storefront.
     * All searching/filtering happens in the backend, never in the browser.
     */
    @GetMapping
    public Object list(@RequestParam(required = false) String q,
                       @RequestParam(required = false, name = "categoryId") Long categoryId,
                       @RequestParam(required = false, name = "category_id") Long categoryIdSnake,
                       @RequestParam(defaultValue = "name") String sort,
                       @RequestParam(defaultValue = "0") int page,
                       @RequestParam(defaultValue = "24") int size) {
        Long category = categoryId != null ? categoryId : categoryIdSnake;
        return products.searchPublic(q, category, sort, page, size, currentUser.optionalUserId());
    }

    @GetMapping("/mine")
    public Object mine() {
        return products.mine(currentUser.requireUserId());
    }

    @GetMapping("/{productId}/releases")
    public Object releases(@PathVariable("productId") String productId,
                                      @RequestParam(defaultValue = "stable", name = "channel") String channel) {
        return products.publicReleases(productId, channel);
    }

    @GetMapping("/{code}")
    public ResponseEntity<?> get(@PathVariable("code") String code) {
        return BaseResponse.ok(products.getPublicByCode(code, currentUser.optionalUserId()), "ok");
    }
}
