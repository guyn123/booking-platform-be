package com.example.booking.payment.util;

import com.example.booking.payment.dto.VietnamBankInfo;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Danh mục mã BIN Napas 6 chữ số của các ngân hàng phổ biến tại Việt Nam (hỗ trợ VietQR 247).
 */
public final class VietnamBankCatalog {

    private static final List<VietnamBankInfo> BANKS = List.of(
            new VietnamBankInfo("970422", "MB", "Ngân hàng TMCP Quân đội (MB Bank)"),
            new VietnamBankInfo("970436", "VCB", "Ngân hàng TMCP Ngoại thương Việt Nam (Vietcombank)"),
            new VietnamBankInfo("970407", "TCB", "Ngân hàng TMCP Kỹ thương Việt Nam (Techcombank)"),
            new VietnamBankInfo("970418", "BIDV", "Ngân hàng TMCP Đầu tư và Phát triển Việt Nam (BIDV)"),
            new VietnamBankInfo("970415", "VietinBank", "Ngân hàng TMCP Công thương Việt Nam (VietinBank)"),
            new VietnamBankInfo("970416", "ACB", "Ngân hàng TMCP Á Châu (ACB)"),
            new VietnamBankInfo("970432", "VPBank", "Ngân hàng TMCP Việt Nam Thịnh Vượng (VPBank)"),
            new VietnamBankInfo("970423", "TPBank", "Ngân hàng TMCP Tiên Phong (TPBank)"),
            new VietnamBankInfo("970403", "Sacombank", "Ngân hàng TMCP Sài Gòn Thương Tín (Sacombank)"),
            new VietnamBankInfo("970405", "Agribank", "Ngân hàng Nông nghiệp và Phát triển Nông thôn (Agribank)"),
            new VietnamBankInfo("970441", "VIB", "Ngân hàng TMCP Quốc tế Việt Nam (VIB)"),
            new VietnamBankInfo("970437", "HDBank", "Ngân hàng TMCP Phát triển TP.HCM (HDBank)"),
            new VietnamBankInfo("970426", "MSB", "Ngân hàng TMCP Hàng Hải Việt Nam (MSB)"),
            new VietnamBankInfo("970448", "OCB", "Ngân hàng TMCP Phương Đông (OCB)"),
            new VietnamBankInfo("970443", "SHB", "Ngân hàng TMCP Sài Gòn - Hà Nội (SHB)"),
            new VietnamBankInfo("970440", "SeABank", "Ngân hàng TMCP Đông Nam Á (SeABank)"),
            new VietnamBankInfo("970431", "Eximbank", "Ngân hàng TMCP Xuất Nhập khẩu Việt Nam (Eximbank)"),
            new VietnamBankInfo("970449", "LPBank", "Ngân hàng TMCP Lộc Phát Việt Nam (LPBank)")
    );

    private static final Map<String, VietnamBankInfo> BY_BIN = BANKS.stream()
            .collect(Collectors.toUnmodifiableMap(VietnamBankInfo::bin, Function.identity()));

    private VietnamBankCatalog() {
    }

    public static List<VietnamBankInfo> listAll() {
        return BANKS;
    }

    public static Optional<VietnamBankInfo> findByBin(String bin) {
        if (bin == null || bin.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(BY_BIN.get(bin.trim()));
    }

    public static String resolveShortName(String bin) {
        return findByBin(bin).map(VietnamBankInfo::shortName).orElse(null);
    }
}
