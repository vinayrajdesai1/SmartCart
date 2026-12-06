package com.smartcart.controller;

import com.smartcart.dao.ProductDAO;
import com.smartcart.dao.ReviewDAO;
import com.smartcart.model.Product;
import com.smartcart.web.NotFoundException;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final ProductDAO productDAO;
    private final ReviewDAO reviewDAO;

    public ProductController(ProductDAO productDAO, ReviewDAO reviewDAO) {
        this.productDAO = productDAO;
        this.reviewDAO = reviewDAO;
    }

    @GetMapping
    public List<Product> all() {
        return productDAO.getAllProducts();
    }

    /** Soft-deleted products are not shown to customers. */
    @GetMapping("/{productId}")
    public Product one(@PathVariable String productId) {
        Product p = productDAO.getActiveById(productId);
        if (p == null) throw new NotFoundException("Product not found");
        return p;
    }

    @GetMapping("/{productId}/reviews")
    public List<Map<String, Object>> reviews(@PathVariable String productId) {
        return reviewDAO.findByProduct(productId);
    }

    @GetMapping("/{productId}/rating")
    public Map<String, Object> rating(@PathVariable String productId) {
        return reviewDAO.ratingSummary(productId);
    }
}
