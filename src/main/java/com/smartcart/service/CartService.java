package com.smartcart.service;

import com.smartcart.dao.ProductDAO;
import com.smartcart.model.Cart;
import com.smartcart.model.CartItem;
import com.smartcart.model.Product;
import com.smartcart.model.User;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Service;

/**
 * The bag lives in the HTTP session (works for guests too).
 * Each time it is read, product data is refreshed from the database so the
 * bag never shows an old price or a product the admin has removed.
 */
@Service
public class CartService {

    public static final int MAX_QTY_PER_LINE = 20;
    private static final String SESSION_KEY = "cart";

    private final ProductDAO productDAO;

    public CartService(ProductDAO productDAO) {
        this.productDAO = productDAO;
    }

    public Cart current(HttpSession session, User user) {
        Cart cart = (Cart) session.getAttribute(SESSION_KEY);
        if (cart == null) {
            cart = new Cart();
            session.setAttribute(SESSION_KEY, cart);
        }
        cart.setCustomerType(user != null && user.getCustomerType() != null ? user.getCustomerType() : "REGULAR");
        return cart;
    }

    /** Current cart with fresh prices; unavailable products are dropped. */
    public Cart refreshed(HttpSession session, User user) {
        Cart cart = current(session, user);
        cart.getItems().removeIf(it -> {
            Product db = productDAO.getActiveById(it.getProduct().getProductId());
            if (db == null) return true;
            it.setProduct(db);
            return false;
        });
        return cart;
    }

    public void add(Cart cart, String productId, int qty) {
        if (qty <= 0) throw new IllegalArgumentException("Quantity must be at least 1");
        Product p = productDAO.getActiveById(productId);
        if (p == null) throw new IllegalArgumentException("Product not found");

        CartItem existing = cart.findItem(productId);
        int newQty = (existing == null ? 0 : existing.getQuantity()) + qty;
        if (newQty > p.getStock())
            throw new IllegalArgumentException(p.getStock() == 0 ? "Sorry, this is sold out"
                    : "Only " + p.getStock() + " in stock");
        if (newQty > MAX_QTY_PER_LINE)
            throw new IllegalArgumentException("You can buy up to " + MAX_QTY_PER_LINE + " of one item");

        if (existing == null) cart.getItems().add(new CartItem(p, qty));
        else {
            existing.setProduct(p);
            existing.setQuantity(newQty);
        }
    }

    public void update(Cart cart, String productId, int qty) {
        CartItem item = cart.findItem(productId);
        if (item == null) throw new IllegalArgumentException("Item not in bag");
        if (qty <= 0) {
            cart.getItems().remove(item);
            return;
        }
        Product p = productDAO.getActiveById(productId);
        if (p == null) {
            cart.getItems().remove(item);
            throw new IllegalArgumentException("This product is no longer available");
        }
        if (qty > p.getStock()) throw new IllegalArgumentException("Only " + p.getStock() + " in stock");
        if (qty > MAX_QTY_PER_LINE)
            throw new IllegalArgumentException("You can buy up to " + MAX_QTY_PER_LINE + " of one item");
        item.setProduct(p);
        item.setQuantity(qty);
    }

    public void remove(Cart cart, String productId) {
        CartItem item = cart.findItem(productId);
        if (item != null) cart.getItems().remove(item);
    }
}
