package com.example.booking.pricing.dto;

import java.util.List;

/**
 * Kết quả tính giá trọn vẹn cho một lượt đặt chỗ (tổng tiền, tiền cọc và chi tiết tách giá).
 */
public record PriceCalculationResult(
        long priceTotal,
        long depositRequired,
        short depositPercent,
        long totalDurationMinutes,
        List<PriceBreakdownItem> priceBreakdown
) {
}
