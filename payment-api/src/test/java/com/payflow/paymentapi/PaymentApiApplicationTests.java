package com.payflow.paymentapi;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
        "spring.r2dbc.url=r2dbc:postgresql://localhost:5432/payment_api",
        "spring.r2dbc.username=payment",
        "spring.r2dbc.password=payment",
        "security.jwt.secret=01234567890123456789012345678901"
})
class PaymentApiApplicationTests {

    @Test
    void contextLoads() {
    }
}
