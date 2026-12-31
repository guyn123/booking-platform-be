package com.example.booking.auth.repository;

import com.example.booking.auth.entity.AppUser;
import com.example.booking.auth.entity.enums.UserRole;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {

    Optional<AppUser> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    List<AppUser> findAllByTenantIdOrderByCreatedAtAsc(UUID tenantId);

    List<AppUser> findAllByTenantIdIn(Collection<UUID> tenantIds);

    Optional<AppUser> findByIdAndTenantId(UUID id, UUID tenantId);

    long countByRole(UserRole role);
}
