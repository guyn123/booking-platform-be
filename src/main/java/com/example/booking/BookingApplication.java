package com.example.booking;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class BookingApplication {

	public static void main(String[] args) {
		if (System.getProperty("java.net.preferIPv4Addresses") == null) {
			System.setProperty("java.net.preferIPv4Addresses", "true");
		}
		SpringApplication.run(BookingApplication.class, args);
	}

}
