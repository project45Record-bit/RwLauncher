package net.kdt.pojavlaunch.fragments;

import androidx.annotation.Keep;

import net.kdt.pojavlaunch.dashboard.DashboardFragment;

/**
 * Compatibility alias for fragment state saved by older installations.
 * The old Pojav menu is gone; restored instances open the packaged dashboard.
 */
@Keep
@Deprecated
public class MainMenuFragment extends DashboardFragment {
    public static final String TAG = "MainMenuFragment";

    public MainMenuFragment() {
        super();
    }
}
