package com.example.booking.discovery;

import com.example.booking.discovery.util.VietnameseTextNormalizer;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class VietnameseTextNormalizerTest {

    @Test
    void normalize_stripsVietnameseDiacriticsAndHandlesDStroke() {
        assertThat(VietnameseTextNormalizer.normalize("TP. Hồ Chí Minh")).isEqualTo("tp. ho chi minh");
        assertThat(VietnameseTextNormalizer.normalize("TP. Ho Chi Minh")).isEqualTo("tp. ho chi minh");
        assertThat(VietnameseTextNormalizer.normalize("  Quận Đống Đa  ")).isEqualTo("quan dong da");
        assertThat(VietnameseTextNormalizer.normalize("Thảm PVC")).isEqualTo("tham pvc");
        assertThat(VietnameseTextNormalizer.normalize(null)).isEmpty();
    }

    @Test
    void preferDisplayLabel_prefersAccentedVietnameseLabelOverAsciiVariant() {
        assertThat(VietnameseTextNormalizer.preferDisplayLabel("TP. Ho Chi Minh", "TP. Hồ Chí Minh"))
                .isEqualTo("TP. Hồ Chí Minh");
        assertThat(VietnameseTextNormalizer.preferDisplayLabel("TP. Hồ Chí Minh", "TP. Ho Chi Minh"))
                .isEqualTo("TP. Hồ Chí Minh");
        assertThat(VietnameseTextNormalizer.preferDisplayLabel("Quan 1", "Quận 1"))
                .isEqualTo("Quận 1");
    }

    @Test
    void containsAndEqualsNormalized_matchAcrossDiacriticsAndCase() {
        assertThat(VietnameseTextNormalizer.equalsNormalized("Thảm PVC", "tham pvc")).isTrue();
        assertThat(VietnameseTextNormalizer.containsNormalized("Sân cầu lông Nguyễn Trãi", "nguyen trai")).isTrue();
        assertThat(VietnameseTextNormalizer.containsNormalized("Phòng học nhóm Thủ Đức", "thu duc")).isTrue();
        assertThat(VietnameseTextNormalizer.containsNormalized("Quận 7", "quan 1")).isFalse();
    }
}
