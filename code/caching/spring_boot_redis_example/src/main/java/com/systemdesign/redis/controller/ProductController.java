package com.systemdesign.redis.controller;

import com.systemdesign.redis.model.Product;
import com.systemdesign.redis.service.ProductCacheService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final ProductCacheService cacheService;

    public ProductController(ProductCacheService cacheService) {
        this.cacheService = cacheService;
    }

    @GetMapping("/{id}")
    public ResponseEntity<Product> getProduct(@PathVariable String id) {
        return cacheService.getProductWithStampedeProtection(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/view")
    public ResponseEntity<Map<String, Object>> recordView(@PathVariable String id) {
        long views = cacheService.recordProductView(id);
        return ResponseEntity.ok(Map.of("productId", id, "views", views));
    }

    @GetMapping("/trending")
    public ResponseEntity<Set<String>> getTrending(@RequestParam(defaultValue = "5") int limit) {
        return ResponseEntity.ok(cacheService.getTopTrendingProducts(limit));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Product> updateProduct(@PathVariable String id, @RequestBody Product product) {
        product.setId(id);
        return ResponseEntity.ok(cacheService.updateProduct(product));
    }
}
