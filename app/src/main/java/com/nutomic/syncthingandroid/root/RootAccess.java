package com.nutomic.syncthingandroid.root;

import android.annotation.SuppressLint;
import androidx.annotation.AnyThread;
import eu.chainfire.libsuperuser.Shell;

public final class RootAccess {

    private RootAccess() {
    }

    @AnyThread
    @SuppressLint("ThreadConstraint")
    public static boolean isRootAvailableBlocking() {
        return Shell.SU.available();
    }
}
