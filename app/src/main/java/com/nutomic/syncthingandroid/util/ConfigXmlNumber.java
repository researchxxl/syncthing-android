package com.nutomic.syncthingandroid.util;

final class ConfigXmlNumber {
    private ConfigXmlNumber() {
    }

    static String format(float value) {
        String text = Float.toString(value);
        if (text.endsWith(".0")) {
            return text.substring(0, text.length() - 2);
        }
        return text.replace(".0E", "E");
    }
}
