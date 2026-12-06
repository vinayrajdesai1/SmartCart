package com.smartcart.integration;

import com.smartcart.dao.OrderDAO;
import com.smartcart.dao.ProductDAO;
import com.smartcart.model.*;
import com.smartcart.service.OrderService;
import com.smartcart.support.IntegrationTest;
import com.smartcart.web.NotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.*;

class OrderLifecycleTest extends IntegrationTest {

    @Autowired OrderService orders;
    @Autowired OrderDAO orderDAO;
    @Autowired ProductDAO productDAO;

    private int placeOrder(User u, String productId, int qty) {
        Cart cart = new Cart();
        cart.setCustomerType(u.getCustomerType());
        cart.getItems().add(new CartItem(productDAO.getById(productId), qty));
        return orders.placeFromCart(cart, u, address()).orderId();
    }

    @Test
    void placingAnOrderTakesStockAndStartsTheHistory() {
        User u = newCustomer();
        int before = productDAO.getById("P113").getStock();
        int id = placeOrder(u, "P113", 2);

        Order o = orderDAO.findById(id);
        assertThat(o.getStatus()).isEqualTo("PLACED");
        assertThat(o.getHistory()).extracting(StatusChange::status).containsExactly("PLACED");
        assertThat(productDAO.getById("P113").getStock()).isEqualTo(before - 2);
    }

    @Test
    void orderIsPricedFromTheDatabaseNotFromTheCart() {
        User u = newCustomer();
        Cart cart = new Cart();
        cart.setCustomerType("VIP");   // the cart claims VIP and a fake price
        cart.getItems().add(new CartItem(new Product("P111", "Water Bottle", "Home", new java.math.BigDecimal("1.00"), 999), 1));
        int id = orders.placeFromCart(cart, u, address()).orderId();
        Order o = orderDAO.findById(id);
        // Real price 699, REGULAR customer, 18% GST.
        assertThat(o.getFinalAmount()).isEqualByComparingTo("824.82");
        assertThat(o.getCustomerType()).isEqualTo("REGULAR");
    }

    @Test
    void adminWalksTheOrderThroughEveryStageAndHistoryRecordsEachOne() {
        User u = newCustomer();
        int id = placeOrder(u, "P113", 1);
        for (OrderStatus s : new OrderStatus[]{OrderStatus.PACKED, OrderStatus.SHIPPED,
                OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED}) {
            orders.adminChangeStatus(id, s, admin(), null);
        }
        Order o = orderDAO.findById(id);
        assertThat(o.getStatus()).isEqualTo("DELIVERED");
        assertThat(o.getHistory()).extracting(StatusChange::status)
                .containsExactly("PLACED", "PACKED", "SHIPPED", "OUT_FOR_DELIVERY", "DELIVERED");
    }

    @Test
    void statusCannotSkipAhead() {
        int id = placeOrder(newCustomer(), "P113", 1);
        assertThatThrownBy(() -> orders.adminChangeStatus(id, OrderStatus.DELIVERED, admin(), null))
                .isInstanceOf(IllegalStateException.class);
        assertThat(orderDAO.findById(id).getStatus()).isEqualTo("PLACED");
    }

    @Test
    void customerCancelBeforeShippingReturnsStock() {
        User u = newCustomer();
        int before = productDAO.getById("P114").getStock();
        int id = placeOrder(u, "P114", 3);
        orders.adminChangeStatus(id, OrderStatus.PACKED, admin(), null);
        orders.customerCancel(id, u, "Changed my mind");

        Order o = orderDAO.findById(id);
        assertThat(o.getStatus()).isEqualTo("CANCELLED");
        assertThat(o.getCancelReason()).isEqualTo("Changed my mind");
        assertThat(productDAO.getById("P114").getStock()).isEqualTo(before);
        assertThatThrownBy(() -> orders.customerCancel(id, u, "again")).isInstanceOf(IllegalStateException.class);
        assertThat(productDAO.getById("P114").getStock()).isEqualTo(before);   // not restored twice
    }

    @Test
    void cannotCancelOnceShipped() {
        User u = newCustomer();
        int id = placeOrder(u, "P113", 1);
        orders.adminChangeStatus(id, OrderStatus.PACKED, admin(), null);
        orders.adminChangeStatus(id, OrderStatus.SHIPPED, admin(), null);
        assertThatThrownBy(() -> orders.customerCancel(id, u, "too late"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("can no longer be cancelled");
    }

    @Test
    void customersCannotTouchSomeoneElsesOrder() {
        int id = placeOrder(newCustomer(), "P113", 1);
        User stranger = newCustomer();
        assertThatThrownBy(() -> orders.customerCancel(id, stranger, "mine now"))
                .isInstanceOf(NotFoundException.class);
        assertThat(orders.ordersFor(stranger)).isEmpty();
    }

    @Test
    void cannotOrderMoreThanInStock() {
        User u = newCustomer();
        int stock = productDAO.getById("P112").getStock();
        Cart cart = new Cart();
        cart.getItems().add(new CartItem(productDAO.getById("P112"), stock + 1));
        assertThatThrownBy(() -> orders.placeFromCart(cart, u, address())).isInstanceOf(RuntimeException.class);
        assertThat(productDAO.getById("P112").getStock()).isEqualTo(stock);   // nothing half-done
    }

    @Test
    void invalidAddressIsRejectedBeforeAnythingIsWritten() {
        User u = newCustomer();
        int stock = productDAO.getById("P113").getStock();
        Cart cart = new Cart();
        cart.getItems().add(new CartItem(productDAO.getById("P113"), 1));
        var bad = new OrderService.Address("12 MG Road", "Pune", "MH", "4110", "98765");
        assertThatThrownBy(() -> orders.placeFromCart(cart, u, bad)).isInstanceOf(IllegalArgumentException.class);
        assertThat(productDAO.getById("P113").getStock()).isEqualTo(stock);
        assertThat(orders.ordersFor(u)).isEmpty();
    }
}
