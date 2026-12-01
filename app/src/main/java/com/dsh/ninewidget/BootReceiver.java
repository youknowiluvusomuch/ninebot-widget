package com.dsh.ninewidget;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 开机 / 覆盖安装 / 时间变更后把定时刷新重新排上。 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        Context ctx = c.getApplicationContext();
        if (!Store.hasLogin(ctx)) return;
        if (Store.getBool(ctx, "auto_on", true)) {
            Ticker.start(ctx);
        }
    }
}
