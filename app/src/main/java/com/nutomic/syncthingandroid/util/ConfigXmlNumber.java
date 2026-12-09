package com.nutomic.syncthingandroid.util;

import java.math.BigDecimal;

final class ConfigXmlNumber {
    private ConfigXmlNumber() {
    }

    static double parse(String value) {
        double parsed = Double.parseDouble(value);
        if (Double.isNaN(parsed) || Double.isInfinite(parsed)) {
            throw new NumberFormatException("Non-finite config value: " + value);
        }
        return parsed;
    }

    static String format(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            throw new IllegalArgumentException("Non-finite config value: " + value);
        }
        if (Double.doubleToRawLongBits(value) == Double.doubleToRawLongBits(-0.0d)) {
            return "-0";
        }
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }
}
