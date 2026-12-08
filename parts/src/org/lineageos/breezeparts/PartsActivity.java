// SPDX-License-Identifier: Apache-2.0

package org.lineageos.breezeparts;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.UserHandle;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.preference.SwitchPreference;
import android.view.MenuItem;
import android.widget.Toast;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PartsActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getActionBar() != null) {
            getActionBar().setDisplayHomeAsUpEnabled(true);
        }
        if (savedInstanceState == null) {
            getFragmentManager().beginTransaction()
                    .replace(android.R.id.content, new PartsFragment())
                    .commit();
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    public static final class PartsFragment extends PreferenceFragment {
        private static final Pattern FPS_VALUE = Pattern.compile(
                "fps: ([0-9]+\\.[0-9]+) duration:[0-9]+ frame_count:[0-9]+");

        private SwitchPreference mNightCharging;
        private Preference mMeasuredFps;

        @Override
        public void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            addPreferencesFromResource(R.xml.parts_settings);
            mNightCharging = (SwitchPreference) findPreference("night_charging");
            mNightCharging.setOnPreferenceChangeListener((preference, value) -> {
                if (UserHandle.myUserId() != UserHandle.USER_SYSTEM) {
                    return false;
                }
                boolean enabled = (boolean) value;
                if (!KernelNodes.setNightCharging(enabled)) {
                    refreshNightCharging();
                    Toast.makeText(getActivity(), R.string.write_failed, Toast.LENGTH_SHORT)
                            .show();
                    return false;
                }
                getActivity().getSharedPreferences(KernelNodes.PREFERENCES, Context.MODE_PRIVATE)
                        .edit().putBoolean(KernelNodes.NIGHT_CHARGING_KEY, enabled).apply();
                return true;
            });
            mMeasuredFps = findPreference("measured_fps");
            mMeasuredFps.setOnPreferenceClickListener(preference -> {
                refreshFrameRate();
                return true;
            });
        }

        @Override
        public void onResume() {
            super.onResume();
            refreshNightCharging();
            refreshFrameRate();
        }

        private void refreshNightCharging() {
            Boolean enabled = KernelNodes.readNightCharging();
            mNightCharging.setChecked(Boolean.TRUE.equals(enabled));
            mNightCharging.setEnabled(enabled != null
                    && UserHandle.myUserId() == UserHandle.USER_SYSTEM
                    && KernelNodes.canSetNightCharging());
            mNightCharging.setSummary(enabled == null
                    ? R.string.unavailable : R.string.night_charging_summary);
        }

        private void refreshFrameRate() {
            String raw = KernelNodes.readFrameRate();
            Matcher matcher = FPS_VALUE.matcher(raw == null ? "" : raw);
            mMeasuredFps.setSummary(matcher.matches()
                    ? getString(R.string.measured_fps_summary, matcher.group(1))
                    : getString(R.string.unavailable));
        }
    }
}
