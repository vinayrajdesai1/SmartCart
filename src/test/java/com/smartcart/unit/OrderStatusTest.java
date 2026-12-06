package com.smartcart.unit;

import com.smartcart.model.OrderStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static com.smartcart.model.OrderStatus.*;
import static org.assertj.core.api.Assertions.*;

class OrderStatusTest {

    @Test
    void forwardPathIsPlacedPackedShippedOutForDeliveryDelivered() {
        assertThat(PLACED.nextForwardStep()).isEqualTo(PACKED);
        assertThat(PACKED.nextForwardStep()).isEqualTo(SHIPPED);
        assertThat(SHIPPED.nextForwardStep()).isEqualTo(OUT_FOR_DELIVERY);
        assertThat(OUT_FOR_DELIVERY.nextForwardStep()).isEqualTo(DELIVERED);
        assertThat(DELIVERED.nextForwardStep()).isNull();
    }

    @Test
    void cannotSkipOrGoBackwards() {
        assertThat(PLACED.canMoveTo(SHIPPED)).isFalse();
        assertThat(PLACED.canMoveTo(DELIVERED)).isFalse();
        assertThat(SHIPPED.canMoveTo(PACKED)).isFalse();
        assertThat(DELIVERED.canMoveTo(PLACED)).isFalse();
    }

    @Test
    void cancellableOnlyBeforeShipping() {
        assertThat(PLACED.isCancellable()).isTrue();
        assertThat(PACKED.isCancellable()).isTrue();
        assertThat(SHIPPED.isCancellable()).isFalse();
        assertThat(OUT_FOR_DELIVERY.isCancellable()).isFalse();
        assertThat(DELIVERED.isCancellable()).isFalse();
        assertThat(CANCELLED.isCancellable()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"DELIVERED", "CANCELLED"})
    void endStatesAreFinal(OrderStatus s) {
        assertThat(s.isFinal()).isTrue();
        assertThat(s.nextStatuses()).isEmpty();
    }

    @Test
    void parseIsCaseInsensitiveAndRejectsJunk() {
        assertThat(OrderStatus.parse(" shipped ")).isEqualTo(SHIPPED);
        assertThatThrownBy(() -> OrderStatus.parse("TELEPORTED")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OrderStatus.parse("")).isInstanceOf(IllegalArgumentException.class);
    }
}
