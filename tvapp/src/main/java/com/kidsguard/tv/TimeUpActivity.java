package com.kidsguard.tv;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;

/** 时长耗尽时的全覆盖提示页。 */
public class TimeUpActivity extends Activity {

    public static final String ACTION_DISMISS = "com.kidsguard.tv.TIME_UP_DISMISS";

    private final BroadcastReceiver dismissReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            finish();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_time_up);
        Button back = findViewById(R.id.btn_back);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        IntentFilter f = new IntentFilter(ACTION_DISMISS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(dismissReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(dismissReceiver, f);
        }
    }

    @Override
    protected void onDestroy() {
        try {
            unregisterReceiver(dismissReceiver);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        // 不响应返回键，防止孩子直接退回到应用
    }
}
