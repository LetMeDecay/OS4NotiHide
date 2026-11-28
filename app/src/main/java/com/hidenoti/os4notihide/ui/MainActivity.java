package com.hidenoti.os4notihide.ui;

import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.hidenoti.os4notihide.BuildConfig;
import com.hidenoti.os4notihide.Constants;
import com.hidenoti.os4notihide.R;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

public class MainActivity extends AppCompatActivity {

    private static final AtomicBoolean SERVICE_LISTENER_REGISTERED = new AtomicBoolean(false);
    private static volatile XposedService activeService = null;
    private static volatile WeakReference<MainActivity> currentActivityRef = new WeakReference<>(null);

    private SharedPreferences localPrefs;

    private MaterialCardView statusCard;
    private ImageView statusIcon;
    private TextView statusTitle;
    private TextView statusSubtitle;
    private TextView scopeText;
    private MaterialSwitch switchSettings;
    private MaterialSwitch switchSystemUi;
    private MaterialSwitch switchHideLowToo;
    private MaterialSwitch switchHideIcon;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_main);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root_container), (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            return WindowInsetsCompat.CONSUMED;
        });

        localPrefs = getSharedPreferences(Constants.LOCAL_PREFS_NAME, MODE_PRIVATE);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setSubtitle("v" + BuildConfig.VERSION_NAME);

        statusCard = findViewById(R.id.card_status);
        statusIcon = findViewById(R.id.img_status);
        statusTitle = findViewById(R.id.tv_status_title);
        statusSubtitle = findViewById(R.id.tv_status_subtitle);
        scopeText = findViewById(R.id.tv_scope_detail);
        switchSettings = findViewById(R.id.switch_enable_settings);
        switchSystemUi = findViewById(R.id.switch_enable_systemui);
        switchHideLowToo = findViewById(R.id.switch_hide_low_too);
        switchHideIcon = findViewById(R.id.switch_hide_launcher);
        MaterialButton btnOpenSettings = findViewById(R.id.btn_open_notif_settings);

        boolean enableSettings = localPrefs.getBoolean(Constants.KEY_ENABLE_SETTINGS, true);
        boolean enableSystemUi = localPrefs.getBoolean(Constants.KEY_ENABLE_SYSTEMUI, true);
        boolean hideLowToo = localPrefs.getBoolean(Constants.KEY_HIDE_LOW_IMPORTANCE, false);
        switchSettings.setChecked(enableSettings);
        switchSystemUi.setChecked(enableSystemUi);
        switchHideLowToo.setChecked(hideLowToo);
        switchHideLowToo.setEnabled(enableSystemUi);
        switchHideIcon.setChecked(isLauncherIconHidden());

        switchSettings.setOnCheckedChangeListener((buttonView, isChecked) -> {
            localPrefs.edit().putBoolean(Constants.KEY_ENABLE_SETTINGS, isChecked).apply();
            syncToRemotePrefs();
        });

        switchSystemUi.setOnCheckedChangeListener((buttonView, isChecked) -> {
            switchHideLowToo.setEnabled(isChecked);
            localPrefs.edit().putBoolean(Constants.KEY_ENABLE_SYSTEMUI, isChecked).apply();
            syncToRemotePrefs();
        });

        switchHideLowToo.setOnCheckedChangeListener((buttonView, isChecked) -> {
            localPrefs.edit().putBoolean(Constants.KEY_HIDE_LOW_IMPORTANCE, isChecked).apply();
            syncToRemotePrefs();
        });

        switchHideIcon.setOnCheckedChangeListener((buttonView, isChecked) -> setLauncherIconHidden(isChecked));

        btnOpenSettings.setOnClickListener(v -> openNotificationSettings());

        currentActivityRef = new WeakReference<>(this);
        ensureServiceListenerRegistered();
        refreshServiceStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        currentActivityRef = new WeakReference<>(this);
        refreshServiceStatus();
    }

    @Override
    protected void onDestroy() {
        if (currentActivityRef.get() == this) {
            currentActivityRef.clear();
        }
        super.onDestroy();
    }

    private static void ensureServiceListenerRegistered() {
        if (SERVICE_LISTENER_REGISTERED.compareAndSet(false, true)) {
            XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
                @Override
                public void onServiceBind(@NonNull XposedService service) {
                    activeService = service;
                    MainActivity activity = currentActivityRef.get();
                    if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
                        activity.runOnUiThread(() -> {
                            activity.syncFromOrToRemotePrefs();
                            activity.refreshServiceStatus();
                        });
                    }
                }

                @Override
                public void onServiceDied(@NonNull XposedService service) {
                    if (activeService == service) {
                        activeService = null;
                    }
                    MainActivity activity = currentActivityRef.get();
                    if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
                        activity.runOnUiThread(activity::refreshServiceStatus);
                    }
                }
            });
        }
    }

    private void syncFromOrToRemotePrefs() {
        XposedService service = activeService;
        if (service == null) {
            return;
        }
        try {
            SharedPreferences remote = service.getRemotePreferences(Constants.PREFS_GROUP);
            if (remote.getAll().isEmpty()) {
                syncToRemotePrefs();
            } else {
                boolean remoteSettings = remote.getBoolean(Constants.KEY_ENABLE_SETTINGS, true);
                boolean remoteSystemUi = remote.getBoolean(Constants.KEY_ENABLE_SYSTEMUI, true);
                boolean remoteHideLow = remote.getBoolean(Constants.KEY_HIDE_LOW_IMPORTANCE, false);
                localPrefs.edit()
                        .putBoolean(Constants.KEY_ENABLE_SETTINGS, remoteSettings)
                        .putBoolean(Constants.KEY_ENABLE_SYSTEMUI, remoteSystemUi)
                        .putBoolean(Constants.KEY_HIDE_LOW_IMPORTANCE, remoteHideLow)
                        .apply();
                switchSettings.setChecked(remoteSettings);
                switchSystemUi.setChecked(remoteSystemUi);
                switchHideLowToo.setChecked(remoteHideLow);
                switchHideLowToo.setEnabled(remoteSystemUi);
            }
        } catch (Throwable ignored) {
        }
    }

    private void syncToRemotePrefs() {
        XposedService service = activeService;
        if (service == null) {
            return;
        }
        try {
            SharedPreferences remote = service.getRemotePreferences(Constants.PREFS_GROUP);
            remote.edit()
                    .putBoolean(Constants.KEY_ENABLE_SETTINGS, switchSettings.isChecked())
                    .putBoolean(Constants.KEY_ENABLE_SYSTEMUI, switchSystemUi.isChecked())
                    .putBoolean(Constants.KEY_HIDE_LOW_IMPORTANCE, switchHideLowToo.isChecked())
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    private void refreshServiceStatus() {
        XposedService service = activeService;
        if (service != null) {
            statusCard.setCardBackgroundColor(ContextCompat.getColor(this, R.color.status_active_bg));
            statusIcon.setColorFilter(ContextCompat.getColor(this, R.color.status_active_fg));
            statusTitle.setText(R.string.status_active);
            statusTitle.setTextColor(ContextCompat.getColor(this, R.color.status_active_fg));

            String frameworkInfo = getString(
                    R.string.status_framework_info,
                    service.getFrameworkName(),
                    service.getFrameworkVersion(),
                    service.getApiVersion()
            );
            statusSubtitle.setText(frameworkInfo);

            List<String> scope = service.getScope();
            boolean hasSettings = scope != null && scope.contains(Constants.PKG_SETTINGS);
            boolean hasSystemUi = scope != null && scope.contains(Constants.PKG_SYSTEMUI);
            scopeText.setText(getString(
                    R.string.status_scope_format,
                    hasSettings ? getString(R.string.scope_ok) : getString(R.string.scope_missing),
                    hasSystemUi ? getString(R.string.scope_ok) : getString(R.string.scope_missing)
            ));
        } else {
            statusCard.setCardBackgroundColor(ContextCompat.getColor(this, R.color.status_inactive_bg));
            statusIcon.setColorFilter(ContextCompat.getColor(this, R.color.status_inactive_fg));
            statusTitle.setText(R.string.status_inactive);
            statusTitle.setTextColor(ContextCompat.getColor(this, R.color.status_inactive_fg));
            statusSubtitle.setText(R.string.status_inactive_hint);
            scopeText.setText(R.string.status_scope_default);
        }
    }

    private ComponentName getLauncherAlias() {
        return new ComponentName(this, getPackageName() + ".LauncherAlias");
    }

    private boolean isLauncherIconHidden() {
        int state = getPackageManager().getComponentEnabledSetting(getLauncherAlias());
        return state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
    }

    private void setLauncherIconHidden(boolean hidden) {
        getPackageManager().setComponentEnabledSetting(
                getLauncherAlias(),
                hidden
                        ? PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                        : PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
        );
    }

    private void openNotificationSettings() {
        Intent intent = new Intent(Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS);
        try {
            startActivity(intent);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Throwable ignored) {
                Toast.makeText(this, R.string.open_settings_failed, Toast.LENGTH_SHORT).show();
            }
        }
    }
}
