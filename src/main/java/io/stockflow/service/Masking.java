package io.stockflow.service;

public final class Masking {
    private Masking() {}

    public static String phone(String value) {
        return value != null && value.matches("[0-9]{11}") ? value.substring(0,3) + "****" + value.substring(7) : "***";
    }

    public static String email(String value) {
        int split = value == null ? -1 : value.lastIndexOf('@');
        return split <= 0 ? "***" : prefix(value.substring(0, split), Math.min(2, split - 1))
            + "***" + value.substring(split);
    }

    public static String name(String value) {
        return value == null || value.isBlank() ? "***" : prefix(value, 1) + "*";
    }

    public static String address(String value) {
        return "***";
    }

    private static String prefix(String value, int codePoints) {
        int count = Math.min(codePoints, value.codePointCount(0, value.length()));
        return value.substring(0, value.offsetByCodePoints(0, count));
    }
}
