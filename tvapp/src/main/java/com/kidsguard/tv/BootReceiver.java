package com.kidsguard.tv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 开机后恢复守护服务。 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            try {
                context.startForegroundService(new Intent(context, TimeLimitService.class));
            } catch (Throwable t) {
                context.startService(new Intent(context, TimeLimitService.class));
            }
        }
    }
}
