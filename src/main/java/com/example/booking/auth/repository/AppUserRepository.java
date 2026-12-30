package com.example.booking.auth.repository;

import com.example.booking.auth.entity.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {

    Optional<AppUser> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    List<AppUser> findAllByTenantIdOrderByCreatedAtAsc(UUID tenantId);

    Optional<AppUser> findByIdAndTenantId(UUID id, UUID tenantId);
}
