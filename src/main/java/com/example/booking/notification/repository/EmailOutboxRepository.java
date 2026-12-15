package com.example.booking.notification.repository;

import com.example.booking.notification.entity.EmailOutbox;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface EmailOutboxRepository extends JpaRepository<EmailOutbox, UUID> {
}
