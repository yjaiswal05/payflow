package com.payflow.paymentapi;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
        "spring.r2dbc.url=r2dbc:postgresql://localhost:5432/payment_api",
        "spring.r2dbc.username=payment",
        "spring.r2dbc.password=payment"
})
class PaymentApiApplicationTests {

    @Test
    void contextLoads() {
    }
}
