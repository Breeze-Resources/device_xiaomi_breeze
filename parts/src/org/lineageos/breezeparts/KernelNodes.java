// SPDX-License-Identifier: Apache-2.0

package org.lineageos.breezeparts;

import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;

final class KernelNodes {
    static final String PREFERENCES = "parts";
    static final String NIGHT_CHARGING_KEY = "night_charging";

    private static final String TAG = "BreezeParts";
    // xm_smart_chg.ko adds this attribute to the battery power supply.
    private static final File NIGHT_CHARGING =
            new File("/sys/class/power_supply/battery/night_charging");
    // msm_drm.ko registers this attribute on the primary SDE CRTC.
    private static final File MEASURED_FPS =
            new File("/sys/class/drm/sde-crtc-0/measured_fps");

    private KernelNodes() {}

    static Boolean readNightCharging() {
        String value = read(NIGHT_CHARGING);
        if ("1".equals(value)) {
            return true;
        }
        if ("0".equals(value)) {
            return false;
        }
        return null;
    }

    static boolean canSetNightCharging() {
        return NIGHT_CHARGING.canWrite();
    }

    static boolean setNightCharging(boolean enabled) {
        try (FileWriter writer = new FileWriter(NIGHT_CHARGING)) {
            writer.write(enabled ? "1\n" : "0\n");
        } catch (IOException e) {
            Log.w(TAG, "Failed to write " + NIGHT_CHARGING, e);
            return false;
        }
        return Boolean.valueOf(enabled).equals(readNightCharging());
    }

    static String readFrameRate() {
        return read(MEASURED_FPS);
    }

    private static String read(File node) {
        try (BufferedReader reader = new BufferedReader(new FileReader(node))) {
            String value = reader.readLine();
            return value == null ? null : value.trim();
        } catch (IOException e) {
            Log.d(TAG, "Failed to read " + node, e);
            return null;
        }
    }
}
