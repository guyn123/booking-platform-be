package com.example.booking.audit.service;

import com.example.booking.audit.entity.AuditLog;
import com.example.booking.audit.repository.AuditLogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuditLogServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-31T09:00:00Z");

    @Mock
    private AuditLogRepository auditLogRepository;

    private AuditLogService auditLogService;

    @BeforeEach
    void setUp() {
        auditLogService = new AuditLogService(auditLogRepository, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void record_stripsForbiddenSecretKeysAndNormalizesAction() {
        when(auditLogRepository.save(any(AuditLog.class))).thenAnswer(inv -> inv.getArgument(0));

        UUID tenantId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        Map<String, Object> rawDetail = new LinkedHashMap<>();
        rawDetail.put("bankBin", "970422");
        rawDetail.put("password", "super-secret");
        rawDetail.put("apiKey", "sk-live-123");
        rawDetail.put("refreshToken", "raw-token");
        rawDetail.put("checksumKey", "chk-xyz");
        rawDetail.put("note", "Cập nhật tài khoản nhận cọc");

        auditLogService.record(tenantId, actorId, "OWNER", " venue_bank_updated ", "VENUE", "v-1", rawDetail);

        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogRepository).save(captor.capture());

        AuditLog saved = captor.getValue();
        assertThat(saved.getTenantId()).isEqualTo(tenantId);
        assertThat(saved.getActorUserId()).isEqualTo(actorId);
        assertThat(saved.getActorRole()).isEqualTo("OWNER");
        assertThat(saved.getAction()).isEqualTo("VENUE_BANK_UPDATED");
        assertThat(saved.getCreatedAt()).isEqualTo(NOW);
        assertThat(saved.getDetail())
                .containsEntry("bankBin", "970422")
                .containsEntry("note", "Cập nhật tài khoản nhận cọc")
                .doesNotContainKeys("password", "apiKey", "refreshToken", "checksumKey");
    }

    @Test
    void sanitizeIp_acceptsValidIpv4AndIpv6AndRejectsHostnamesOrGarbage() {
        assertThat(AuditLogService.sanitizeIp("127.0.0.1")).isEqualTo("127.0.0.1");
        assertThat(AuditLogService.sanitizeIp("192.168.1.254")).isEqualTo("192.168.1.254");
        assertThat(AuditLogService.sanitizeIp("0:0:0:0:0:0:0:1")).isEqualTo("0:0:0:0:0:0:0:1");
        assertThat(AuditLogService.sanitizeIp("fe80::1%eth0")).isNotNull();

        assertThat(AuditLogService.sanitizeIp("999.999.999.999")).isNull();
        assertThat(AuditLogService.sanitizeIp("evil.example.com")).isNull();
        assertThat(AuditLogService.sanitizeIp("127.0.0.1; DROP TABLE audit_log;")).isNull();
        assertThat(AuditLogService.sanitizeIp("   ")).isNull();
    }

    @Test
    void maskAccountNo_preservesLastFourDigitsOnly() {
        assertThat(AuditLogService.maskAccountNo("462005492005")).isEqualTo("********2005");
        assertThat(AuditLogService.maskAccountNo("1234")).isEqualTo("****");
        assertThat(AuditLogService.maskAccountNo("12")).isEqualTo("****");
        assertThat(AuditLogService.maskAccountNo("  ")).isNull();
    }
}
