package com.dsh.ninewidget;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Map;

/** 设置界面：填手机号密码 → 登录 → 自动发现车辆，保存后刷新桌面小组件。 */
public class SetupActivity extends Activity {
    private EditText phoneIn, passIn;
    private android.widget.Switch autoSw;
    private android.widget.SeekBar intervalBar;
    private TextView intervalLabel;
    private TextView diagView;
    private TextView status;
    private Button saveBtn;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        buildUi();
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(20), dp(20), dp(16));

        TextView title = new TextView(this);
        title.setText("九号电压小组件");
        title.setTextSize(20);
        title.setGravity(Gravity.START);
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText("用九号出行账号登录一次，桌面小组件就能显示电动车电压。");
        hint.setTextSize(13);
        hint.setPadding(0, dp(8), 0, dp(16));
        root.addView(hint);

        phoneIn = new EditText(this);
        phoneIn.setHint("手机号");
        phoneIn.setInputType(InputType.TYPE_CLASS_PHONE);
        phoneIn.setSingleLine(true);
        phoneIn.setText(Store.get(this, "phone", ""));
        root.addView(phoneIn);

        passIn = new EditText(this);
        passIn.setHint("密码");
        passIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passIn.setSingleLine(true);
        root.addView(passIn);

        status = new TextView(this);
        status.setTextSize(13);
        status.setPadding(0, dp(12), 0, dp(8));
        root.addView(status);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        saveBtn = new Button(this);
        saveBtn.setText("保存并刷新");
        saveBtn.setOnClickListener(v -> doSave());
        row.addView(saveBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button refresh = new Button(this);
        refresh.setText("只刷新");
        refresh.setOnClickListener(v -> {
            status.setText("正在刷新…");
            VoltService.start(this);
            ui.postDelayed(() -> {
                String err = Store.get(this, "last_error", "");
                String volt = Store.get(this, "volt", null);
                status.setText((err != null && !err.isEmpty()) ? ("失败：" + err)
                    : ("当前电压 " + (volt == null ? "—" : volt)));
            }, 4000);
        });
        row.addView(refresh, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        root.addView(row);

        // 自动刷新开关 + 1–180 分钟间隔选择
        autoSw = new android.widget.Switch(this);
        autoSw.setText("自动刷新");
        autoSw.setTextSize(14);
        autoSw.setChecked(Store.getBool(this, "auto_on", true));
        autoSw.setPadding(0, dp(12), 0, 0);
        autoSw.setOnCheckedChangeListener((bv, on) -> {
            Store.putBool(this, "auto_on", on);
            if (on) {
                Ticker.start(this);
                Ticker.askExactAlarmPermission(this);
                Toast.makeText(this, "已开启，每 " + Ticker.minutes(this) + " 分钟刷新",
                    Toast.LENGTH_SHORT).show();
            } else {
                Ticker.stop(this);
                Toast.makeText(this, "已关闭自动刷新（仍可手动点）", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(autoSw);

        intervalLabel = new TextView(this);
        intervalLabel.setTextSize(14);
        intervalLabel.setPadding(0, dp(10), 0, 0);
        root.addView(intervalLabel);

        intervalBar = new android.widget.SeekBar(this);
        intervalBar.setMax(Ticker.MAX_MINUTES - Ticker.MIN_MINUTES); // 0..179
        intervalBar.setProgress(Ticker.minutes(this) - Ticker.MIN_MINUTES);
        intervalBar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(android.widget.SeekBar sb, int p, boolean fromUser) {
                int m = Ticker.MIN_MINUTES + p;
                intervalLabel.setText("刷新间隔：" + m + " 分钟");
            }

            @Override
            public void onStartTrackingTouch(android.widget.SeekBar sb) {}

            @Override
            public void onStopTrackingTouch(android.widget.SeekBar sb) {
                int m = Ticker.MIN_MINUTES + sb.getProgress();
                Ticker.setMinutes(SetupActivity.this, m);
                Ticker.start(SetupActivity.this);
                Store.put(SetupActivity.this, "next_hint",
                    "间隔 " + m + " 分钟");
                Toast.makeText(SetupActivity.this,
                    "已设为每 " + m + " 分钟刷新", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(intervalBar);
        updateIntervalLabel();

        // ① 自启动（ColorOS 隐藏页，最关键）
        Button startup = new Button(this);
        startup.setText("① 允许自启动 ← 先点这个");
        startup.setOnClickListener(v -> {
            String where = OemHelper.openStartupSettings(this);
            Toast.makeText(this, where + "\n把「九号电压」的开关打开", Toast.LENGTH_LONG).show();
        });
        root.addView(startup);

        // ② 电池优化白名单
        Button battery = new Button(this);
        battery.setText("② 允许后台运行（耗电白名单）");
        battery.setOnClickListener(v -> askIgnoreBattery());
        root.addView(battery);

        // ③ 精确闹钟
        Button exact = new Button(this);
        exact.setText("③ 允许「闹钟和提醒」");
        exact.setOnClickListener(v -> {
            OemHelper.openExactAlarmSettings(this);
            Toast.makeText(this, "找到「九号电压」→ 允许", Toast.LENGTH_LONG).show();
        });
        root.addView(exact);

        diagView = new TextView(this);
        diagView.setTextSize(12);
        diagView.setPadding(0, dp(12), 0, 0);
        root.addView(diagView);

        Button rearm = new Button(this);
        rearm.setText("重新启动定时器");
        rearm.setOnClickListener(v -> {
            Ticker.start(this);
            Toast.makeText(this, "已重新排定，每 " + Ticker.minutes(this) + " 分钟",
                Toast.LENGTH_SHORT).show();
            refreshDiag();
        });
        root.addView(rearm);

        TextView foot = new TextView(this);
        foot.setTextSize(12);
        foot.setPadding(0, dp(14), 0, 0);
        String footTxt = Store.hasLogin(this)
            ? ("已登录：" + Store.get(this, "phone", "") + "\n车辆：" + Store.get(this, "vehicle_name", "—"))
            : "还没登录";
        footTxt += "\n\n想让自动刷新稳定，请允许本应用后台运行、不限制耗电，"
            + "并允许「闹钟和提醒」。";
        foot.setText(footTxt);
        root.addView(foot);

        setContentView(root);
        refreshDiag();
    }

    /** 显示定时器与刷新的真实状态，便于判断哪一环断了。 */
    private void refreshDiag() {
        if (diagView == null) return;
        long tick = Store.getLong(this, "last_tick", 0);
        long ok = Store.getLong(this, "updated", 0);
        int ticks = Store.getInt(this, "tick_count", 0);
        int tries = Store.getInt(this, "try_count", 0);
        int oks = Store.getInt(this, "ok_count", 0);
        String err = Store.get(this, "last_error", "");

        StringBuilder sb = new StringBuilder();
        // 三项前提权限的实测状态
        sb.append("权限自检\n");
        sb.append(OemHelper.ignoringBattery(this) ? "  ✅ 后台白名单" : "  ❌ 后台白名单（点②）");
        sb.append("\n");
        sb.append(OemHelper.canExactAlarm(this) ? "  ✅ 精确闹钟" : "  ❌ 精确闹钟（点③）");
        sb.append("\n\n运行状态\n");
        sb.append("间隔 ").append(Ticker.minutes(this)).append(" 分钟");
        sb.append(" · 自动").append(Store.getBool(this, "auto_on", true) ? "开" : "关");
        sb.append("\n闹钟响过：").append(ticks).append(" 次");
        if (tick > 0) sb.append("（").append(VoltWidgetProvider.stamp(String.valueOf(tick))).append("）");
        sb.append("\n尝试刷新：").append(tries).append(" 次，成功 ").append(oks).append(" 次");
        if (ok > 0) sb.append("\n上次成功：").append(VoltWidgetProvider.stamp(String.valueOf(ok)));
        if (err != null && !err.isEmpty()) sb.append("\n错误：").append(err);
        if (ticks == 0) {
            sb.append("\n\n⚠ 定时器一次都没响过 → 被系统掐断了。\n"
                + "请点①②③把三项权限都打开，再点「重新启动定时器」。");
        }
        diagView.setText(sb.toString());
    }

    private void updateIntervalLabel() {
        intervalLabel.setText("刷新间隔：" + Ticker.minutes(this) + " 分钟");
    }

    /** 引导用户把本应用加入「不限制后台/耗电」白名单。 */
    private void askIgnoreBattery() {
        try {
            android.content.Intent i = new android.content.Intent(
                android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(android.net.Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new android.content.Intent(
                    android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception e2) {
                Toast.makeText(this, "请到 设置 → 电池 → 应用耗电管理 里允许后台运行",
                    Toast.LENGTH_LONG).show();
            }
        }
    }

    /** 138****8888 这种打码形式，只用于界面显示。 */
    private static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) return "";
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    private void doSave() {
        final String phone = phoneIn.getText().toString().trim();
        final String pass = passIn.getText().toString().trim();
        if (phone.isEmpty() || pass.isEmpty()) {
            Toast.makeText(this, "请填手机号和密码", Toast.LENGTH_SHORT).show();
            return;
        }
        saveBtn.setEnabled(false);
        status.setText("正在登录…");
        new Thread(() -> {
            try {
                // 只存打码后的手机号用于界面回显，不保留完整号码
                Store.put(this, "phone", maskPhone(phone));
                Store.put(this, "access_token", null);
                Store.put(this, "biz_uid", null);
                Store.put(this, "sn", null);
                Store.put(this, "volt", null);

                // 只用密码换一次 token，不把密码留在本机
                Map<String, String> t = Api.passportLogin(phone, pass);
                Store.saveTokens(this, t);
                String uid = Api.businessLogin(t, Store.deviceId(this));
                Store.put(this, "biz_uid", uid);

                VoltService.refresh(this);
                Ticker.start(this);

                final String volt = Store.get(this, "volt", "—");
                final String name = Store.get(this, "vehicle_name", "九号电动车");
                runOnUiThread(() -> {
                    status.setText("已连接 " + name + "\n当前电压 " + volt);
                    saveBtn.setEnabled(true);
                    Toast.makeText(this, "已保存，桌面小组件开始显示电压", Toast.LENGTH_LONG).show();
                    VoltService.push(this);
                });
            } catch (Throwable t) {
                final String msg = t.getMessage();
                runOnUiThread(() -> {
                    status.setText("失败：" + msg);
                    saveBtn.setEnabled(true);
                });
            }
        }).start();
    }
}
