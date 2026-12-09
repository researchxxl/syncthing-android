package com.nutomic.syncthingandroid.fragments.dialog;

import android.os.Bundle;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import com.nutomic.syncthingandroid.R;
import com.nutomic.syncthingandroid.fragments.NumberPickerFragment;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormatSymbols;

/**
 * Contains the configuration options for trashcan file versioning.
 */

public class TrashCanVersioningFragment extends Fragment {

    private Bundle mArguments;

    @Nullable
    @Override
    public View onCreateView(LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_trashcan_versioning, container, false);
        mArguments = getArguments();
        fillArguments();
        updateNumberPicker();
        updateMaxSize(view);
        return view;
    }

    private void fillArguments() {
        if (missingParameters()) {
            mArguments.putString("cleanoutDays", "0");
        }
        if (!mArguments.containsKey("maxSize")) {
            mArguments.putString("maxSize", "0");
        }
    }

    private boolean missingParameters() {
        return !mArguments.containsKey("cleanoutDays");
    }

    //a NumberPickerFragment is nested in the fragment_trashcan_versioning layout, the values for it are update below.
    private void updateNumberPicker() {
        NumberPickerFragment numberPicker = (NumberPickerFragment) getChildFragmentManager().findFragmentByTag("numberpicker_trashcan_versioning");
        numberPicker.updateNumberPicker(100, 0, getCleanoutDays());
        numberPicker.setOnValueChangedListener((picker, oldVal, newVal) -> updateCleanoutDays((String.valueOf(newVal))));
    }

    private int getCleanoutDays() {
        return Integer.valueOf(mArguments.getString("cleanoutDays"));
    }

    private void updateCleanoutDays(String newValue) {
        mArguments.putString("cleanoutDays", newValue);
    }

    private void updateMaxSize(View view) {
        EditText maxSize = view.findViewById(R.id.trashcan_max_size);
        long bytes;
        try {
            bytes = Math.max(0, Long.parseLong(mArguments.getString("maxSize", "0")));
        } catch (NumberFormatException ignored) {
            bytes = 0;
        }
        String size = BigDecimal.valueOf(bytes)
                .divide(BigDecimal.valueOf(1024L * 1024L))
                .stripTrailingZeros()
                .toPlainString();
        char decimalSeparator = DecimalFormatSymbols.getInstance().getDecimalSeparator();
        maxSize.setText(decimalSeparator == '.' ? size : size.replace('.', decimalSeparator));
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
                    mArguments.putString("maxSize", "0");
                    return;
                }
                if (decimalSeparator != '.') {
                    value = value.replace(decimalSeparator, '.');
                }
                try {
                    long maxSizeBytes = new BigDecimal(value)
                            .multiply(BigDecimal.valueOf(1024L * 1024L))
                            .setScale(0, RoundingMode.HALF_UP)
                            .longValueExact();
                    if (maxSizeBytes >= 0) {
                        mArguments.putString("maxSize", Long.toString(maxSizeBytes));
                    }
                } catch (NumberFormatException | ArithmeticException ignored) {
                }
            }
        });
    }
}
