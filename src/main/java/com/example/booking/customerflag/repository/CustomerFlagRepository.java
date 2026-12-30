package com.example.booking.customerflag.repository;

import com.example.booking.customerflag.entity.CustomerFlag;
import com.example.booking.customerflag.entity.enums.CustomerFlagAction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CustomerFlagRepository extends JpaRepository<CustomerFlag, UUID> {

    List<CustomerFlag> findAllByTenantIdOrderByUpdatedAtDesc(UUID tenantId);

    List<CustomerFlag> findAllByTenantIdAndActionOrderByUpdatedAtDesc(UUID tenantId, CustomerFlagAction action);

    Optional<CustomerFlag> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<CustomerFlag> findByTenantIdAndEmailIgnoreCase(UUID tenantId, String email);

    Optional<CustomerFlag> findByTenantIdAndPhone(UUID tenantId, String phone);
}
