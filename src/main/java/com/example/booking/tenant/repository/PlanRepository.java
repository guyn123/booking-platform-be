package com.example.booking.tenant.repository;

import com.example.booking.tenant.entity.Plan;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PlanRepository extends JpaRepository<Plan, String> {

    List<Plan> findAllByActiveTrueOrderByPriceVndPerMonthAscNameAsc();

    List<Plan> findAllByOrderByPriceVndPerMonthAscCodeAsc();

    long countByActiveTrue();
}
