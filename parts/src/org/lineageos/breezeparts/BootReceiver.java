// SPDX-License-Identifier: Apache-2.0

package org.lineageos.breezeparts;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.UserHandle;

public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                || UserHandle.myUserId() != UserHandle.USER_SYSTEM) {
            return;
        }
        SharedPreferences preferences =
                context.getSharedPreferences(KernelNodes.PREFERENCES, Context.MODE_PRIVATE);
        if (preferences.contains(KernelNodes.NIGHT_CHARGING_KEY)) {
            KernelNodes.setNightCharging(
                    preferences.getBoolean(KernelNodes.NIGHT_CHARGING_KEY, false));
        }
    }
}
