package io.stockflow.web;

import io.stockflow.ops.Operations;
import io.stockflow.ops.RateLimit;
import io.stockflow.service.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import static io.stockflow.web.Api.Error.OUT_OF_STOCK;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderControllerTest {
    @Test
    void preservesOrderErrorWhenWritingAnomalyFails() {
        var orders = mock(OrderService.class);
        var operations = mock(Operations.class);
        var expected = new Api.Fault(OUT_OF_STOCK, 7L);
        when(orders.create(1,"same",null)).thenThrow(expected);
        doThrow(new DataAccessResourceFailureException("unavailable"))
            .when(operations).failure(null,7L,"STOCK_UNAVAILABLE");
        var controller = new OrderController(orders,mock(RateLimit.class),operations);
        var authentication = new TestingAuthenticationToken("1","");
        assertSame(expected,assertThrows(Api.Fault.class,() ->
            controller.create(authentication,new MockHttpServletRequest(),"same",null)));
    }
}
