package com.example.booking.payment.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({PayOsProperties.class, VnPayProperties.class})
public class PaymentConfig {
}
