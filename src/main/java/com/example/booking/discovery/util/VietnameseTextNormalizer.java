package com.example.booking.discovery.util;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Chuẩn hóa chuỗi tiếng Việt không dấu để so khớp tìm kiếm khu vực, tên cơ sở và thuộc tính động.
 */
public final class VietnameseTextNormalizer {

    private static final Pattern COMBINING_DIACRITICS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");

    private VietnameseTextNormalizer() {
    }

    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String replacedD = raw.replace('đ', 'd').replace('Đ', 'D');
        String decomposed = Normalizer.normalize(replacedD, Normalizer.Form.NFD);
        String stripped = COMBINING_DIACRITICS.matcher(decomposed).replaceAll("");
        String collapsed = MULTI_SPACE.matcher(stripped.trim()).replaceAll(" ");
        return collapsed.toLowerCase(Locale.ROOT);
    }

    public static boolean containsNormalized(String haystack, String normalizedNeedle) {
        if (normalizedNeedle == null || normalizedNeedle.isEmpty()) {
            return true;
        }
        if (haystack == null || haystack.isBlank()) {
            return false;
        }
        return normalize(haystack).contains(normalizedNeedle);
    }

    public static boolean equalsNormalized(String left, String right) {
        String a = normalize(left);
        String b = normalize(right);
        return !a.isEmpty() && a.equals(b);
    }

    /**
     * Ưu tiên nhãn hiển thị tiếng Việt có dấu khi gộp các biến thể như "TP. Ho Chi Minh" và "TP. Hồ Chí Minh".
     */
    public static String preferDisplayLabel(String current, String candidate) {
        String cleanCandidate = candidate == null ? "" : MULTI_SPACE.matcher(candidate.trim()).replaceAll(" ");
        if (cleanCandidate.isEmpty()) {
            return current;
        }
        if (current == null || current.isBlank()) {
            return cleanCandidate;
        }
        boolean currentHasAccents = hasVietnameseDiacritics(current);
        boolean candidateHasAccents = hasVietnameseDiacritics(cleanCandidate);
        if (candidateHasAccents && !currentHasAccents) {
            return cleanCandidate;
        }
        if (currentHasAccents && !candidateHasAccents) {
            return current;
        }
        return cleanCandidate.length() > current.length() ? cleanCandidate : current;
    }

    private static boolean hasVietnameseDiacritics(String value) {
        if (value.indexOf('đ') >= 0 || value.indexOf('Đ') >= 0) {
            return true;
        }
        String decomposed = Normalizer.normalize(value, Normalizer.Form.NFD);
        return COMBINING_DIACRITICS.matcher(decomposed).find();
    }
}
