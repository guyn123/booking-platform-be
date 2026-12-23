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
