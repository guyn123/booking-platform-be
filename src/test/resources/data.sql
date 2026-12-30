CREATE VIEW IF NOT EXISTS v_tenant_resource_usage AS
SELECT
    t.id AS tenant_id,
    t.plan_code AS plan_code,
    p.max_resources AS max_resources,
    p.has_reports AS has_reports,
    SUM(CASE WHEN r.is_active = TRUE THEN 1 ELSE 0 END) AS active_resources
FROM tenant t
JOIN plan p ON p.code = t.plan_code
LEFT JOIN resource r ON r.tenant_id = t.id
GROUP BY t.id, t.plan_code, p.max_resources, p.has_reports;

CREATE VIEW IF NOT EXISTS v_booking_payment AS
SELECT
    b.id AS booking_id,
    COALESCE(SUM(
        CASE
            WHEN p.status = 'SUCCEEDED' AND p.kind = 'REFUND' THEN -p.amount
            WHEN p.status = 'SUCCEEDED' THEN p.amount
            ELSE 0
        END
    ), 0) AS net_paid,
    CASE
        WHEN b.price_total = 0 THEN 'PAID'
        WHEN COALESCE(SUM(
            CASE
                WHEN p.status = 'SUCCEEDED' AND p.kind = 'REFUND' THEN -p.amount
                WHEN p.status = 'SUCCEEDED' THEN p.amount
                ELSE 0
            END
        ), 0) >= b.price_total THEN 'PAID'
        WHEN COALESCE(SUM(
            CASE
                WHEN p.status = 'SUCCEEDED' AND p.kind = 'REFUND' THEN -p.amount
                WHEN p.status = 'SUCCEEDED' THEN p.amount
                ELSE 0
            END
        ), 0) <= 0 AND EXISTS (
            SELECT 1 FROM payment pr
            WHERE pr.booking_id = b.id AND pr.status = 'SUCCEEDED' AND pr.kind = 'REFUND'
        ) THEN 'REFUNDED'
        WHEN b.deposit_required > 0 AND COALESCE(SUM(
            CASE
                WHEN p.status = 'SUCCEEDED' AND p.kind = 'REFUND' THEN -p.amount
                WHEN p.status = 'SUCCEEDED' THEN p.amount
                ELSE 0
            END
        ), 0) >= b.deposit_required THEN 'DEPOSIT_PAID'
        WHEN COALESCE(SUM(
            CASE
                WHEN p.status = 'SUCCEEDED' AND p.kind = 'REFUND' THEN -p.amount
                WHEN p.status = 'SUCCEEDED' THEN p.amount
                ELSE 0
            END
        ), 0) > 0 THEN 'PARTIAL'
        ELSE 'UNPAID'
    END AS payment_status
FROM booking b
LEFT JOIN payment p ON p.booking_id = b.id
GROUP BY b.id, b.price_total, b.deposit_required;
