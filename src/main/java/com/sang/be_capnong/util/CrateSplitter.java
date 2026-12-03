package com.sang.be_capnong.util;

import com.sang.be_capnong.enums.CrateSize;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Chia số kg người mua đặt thành các thùng chuẩn theo thứ tự 50 -> 20 -> 10 -> 5 kg
 * để ít thùng nhất (ví dụ: 85 kg -> 1×50kg + 1×20kg + 1×10kg + 1×5kg).
 * Số kg phải là bội số của 5.
 */
public final class CrateSplitter {

    private static final CrateSize[] SIZES = {CrateSize.KG_50, CrateSize.KG_20, CrateSize.KG_10, CrateSize.KG_5};

    public record Split(CrateSize size, int quantity, List<Integer> weights) {
    }

    private CrateSplitter() {
    }

    public static Optional<Split> split(int totalKg) {
        if (totalKg < CrateSize.KG_5.getKg() || totalKg % CrateSize.KG_5.getKg() != 0) return Optional.empty();
        List<Integer> weights = new ArrayList<>();
        int rem = totalKg;
        for (CrateSize size : SIZES) {
            while (rem >= size.getKg()) {
                weights.add(size.getKg());
                rem -= size.getKg();
            }
        }
        if (rem != 0 || weights.isEmpty()) return Optional.empty();
        return Optional.of(new Split(primarySize(weights), weights.size(), List.copyOf(weights)));
    }

    public static CrateSize primarySize(List<Integer> weights) {
        if (weights == null || weights.isEmpty()) return CrateSize.KG_5;
        int max = weights.stream().mapToInt(Integer::intValue).max().orElse(5);
        for (CrateSize s : CrateSize.values()) {
            if (s.getKg() == max) return s;
        }
        return CrateSize.KG_5;
    }

    public static String encodeWeights(List<Integer> weights) {
        if (weights == null || weights.isEmpty()) return null;
        return weights.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    public static List<Integer> decodeWeights(String raw, CrateSize fallbackSize, int fallbackQty) {
        if (raw != null && !raw.isBlank()) {
            List<Integer> list = new ArrayList<>();
            for (String part : raw.split(",")) {
                String t = part.trim();
                if (!t.isEmpty()) {
                    try {
                        int kg = Integer.parseInt(t);
                        if (kg > 0) list.add(kg);
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            if (!list.isEmpty()) return list;
        }
        int kg = fallbackSize != null ? fallbackSize.getKg() : 5;
        int qty = Math.max(0, fallbackQty);
        List<Integer> list = new ArrayList<>(qty);
        for (int i = 0; i < qty; i++) list.add(kg);
        return list;
    }

    public static int crateKgAt(List<Integer> weights, int index1Based, int fallbackKg) {
        if (weights != null && index1Based >= 1 && index1Based <= weights.size()) {
            return weights.get(index1Based - 1);
        }
        return fallbackKg;
    }

    public static BigDecimal sumKg(List<Integer> weights) {
        if (weights == null || weights.isEmpty()) return BigDecimal.ZERO;
        int sum = 0;
        for (int w : weights) sum += w;
        return BigDecimal.valueOf(sum);
    }

    public static BigDecimal sumKgForIndices(List<Integer> weights, Collection<Integer> indices1Based) {
        if (weights == null || indices1Based == null) return BigDecimal.ZERO;
        int sum = 0;
        for (Integer idx : indices1Based) {
            if (idx != null && idx >= 1 && idx <= weights.size()) {
                sum += weights.get(idx - 1);
            }
        }
        return BigDecimal.valueOf(sum);
    }

    public static List<Integer> keepIndices(List<Integer> weights, Collection<Integer> indices1Based) {
        if (weights == null || indices1Based == null) return List.of();
        List<Integer> out = new ArrayList<>();
        List<Integer> sorted = indices1Based.stream().filter(Objects::nonNull).distinct().sorted().toList();
        for (int idx : sorted) {
            if (idx >= 1 && idx <= weights.size()) out.add(weights.get(idx - 1));
        }
        return out;
    }
}
