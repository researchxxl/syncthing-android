package com.nutomic.syncthingandroid.fragments.dialog;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;

import com.nutomic.syncthingandroid.R;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;

final class VersioningMaxSize {

    private static final long MEBIBYTE = 1024L * 1024L;

    private VersioningMaxSize() {
    }

    static void setup(View view, Bundle arguments) {
        String configuredSize = arguments.getString("maxSize", "0");
        long bytes;
        try {
            bytes = Math.max(0, Long.parseLong(configuredSize));
        } catch (NumberFormatException ignored) {
            bytes = 0;
        }
        arguments.putString("maxSize", Long.toString(bytes));

        DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance();
        DecimalFormat format = new DecimalFormat("0.######", symbols);
        format.setGroupingUsed(false);
        EditText maxSize = view.findViewById(R.id.versioning_max_size);
        maxSize.setText(format.format(bytes / (double) MEBIBYTE));
        maxSize.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable editable) {
                String value = editable.toString().trim();
                if (value.isEmpty()) {
                    arguments.putString("maxSize", "0");
                    return;
                }
                char separator = symbols.getDecimalSeparator();
                if (separator != '.') {
                    value = value.replace(separator, '.');
                }
                try {
                    double mebibytes = Double.parseDouble(value);
                    if (Double.isFinite(mebibytes) && mebibytes >= 0
                            && mebibytes <= Long.MAX_VALUE / (double) MEBIBYTE) {
                        arguments.putString("maxSize", Long.toString(Math.round(mebibytes * MEBIBYTE)));
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        });
    }
}
