package com.example.booking.tenant.repository;

import com.example.booking.tenant.entity.Plan;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlanRepository extends JpaRepository<Plan, String> {
}
