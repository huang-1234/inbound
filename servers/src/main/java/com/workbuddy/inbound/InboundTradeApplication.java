package com.workbuddy.inbound;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class InboundTradeApplication {
    public static void main(String[] args) {
        SpringApplication.run(InboundTradeApplication.class, args);
    }
}
