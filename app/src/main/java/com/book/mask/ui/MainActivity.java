package com.book.mask.ui;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import java.util.List;

import com.book.mask.R;
import com.book.mask.constant.Const;
import com.book.mask.config.CustomAppManager;
import com.book.mask.config.CustomApp;
import com.book.mask.lifecycle.AppLifecycleObserver;
import com.book.mask.lifecycle.PowerSaveModeDetector;
import com.book.mask.network.AppConfigManager;
import com.book.mask.network.DeviceInfoReporter;
import com.book.mask.personalize.AppSettingsManager;
import com.book.mask.personalize.LeisureTimeManager;
import com.book.mask.personalize.RelaxManager;
import com.book.mask.network.TextFetcher;
import com.book.mask.util.DateUtils;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.tencent.mmkv.MMKV;

public class MainActivity extends AppCompatActivity implements DialogOutsideDismissCoordinator.Host {

    private static final int NO_PENDING_PERMISSION_REQUEST = 0;
    private static final int REQUEST_OVERLAY_PERMISSION = 1001;
    private static final int REQUEST_ACCESSIBILITY_PERMISSION = 1003;
    private static final int REQUEST_BACKGROUND_PERMISSION = 1004;
    private static final String STATE_PENDING_PERMISSION_REQUEST = "pending_permission_request";
    private static final String STATE_AUTO_OVERLAY_GUIDED = "auto_overlay_guided";
    private static final String STATE_AUTO_ACCESSIBILITY_GUIDED = "auto_accessibility_guided";
    private AppLifecycleObserver appLifecycleObserver;
    private DeviceInfoReporter deviceInfoReporter;
    private RelaxManager relaxManager;
    private LeisureTimeManager leisureTimeManager;
    private SettingsDialogManager settingsDialogManager;
    private HomeNav homeNav;
    private ScheduleNav scheduleNav;
    private GoalNav goalNav;
    private BroadcastReceiver relaxedCountUpdateReceiver;
    private BottomNavigationView bottomNav;
    private AlertDialog permissionDialog;
    private int pendingPermissionRequest = NO_PENDING_PERMISSION_REQUEST;
    // 打开APP时自动引导前两个权限（悬浮窗、无障碍），每个权限一次启动内最多自动跳转一次，避免用户拒绝后陷入死循环
    private boolean autoOverlayGuided = false;
    private boolean autoAccessibilityGuided = false;
    private final Handler themeSyncHandler = new Handler(Looper.getMainLooper());
    private final Runnable delayedThemeSync = () -> {
        AppThemeManager.applyNightMode(this);
        applySystemBarAppearance();
    };
    private final DialogOutsideDismissCoordinator dialogOutsideDismissCoordinator =
            new DialogOutsideDismissCoordinator();
    private PowerSaveModeDetector.Subscription powerSaveSubscription;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        AppThemeManager.applyNightMode(this);
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            pendingPermissionRequest = savedInstanceState.getInt(
                    STATE_PENDING_PERMISSION_REQUEST,
                    NO_PENDING_PERMISSION_REQUEST
            );
            autoOverlayGuided = savedInstanceState.getBoolean(STATE_AUTO_OVERLAY_GUIDED, false);
            autoAccessibilityGuided =
                    savedInstanceState.getBoolean(STATE_AUTO_ACCESSIBILITY_GUIDED, false);
        }
        EdgeToEdge.enable(this);
        applySystemBarAppearance();
        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            // 系统栏已在根布局统一让开，这里必须消费掉：原样返回会继续下发给子 View，
            // 而 BottomNavigationView 自带的 inset 处理会把同一份底部 inset 再加成自己的
            // paddingBottom，把固定高度（55dp）的底栏内容整个挤没，只剩背景胶囊。
            // 将来若有子 View 需要 inset，应在此处按需分发，不要恢复成原样返回。
            return WindowInsetsCompat.CONSUMED;
        });

        relaxManager = new RelaxManager(this);
        settingsDialogManager = new SettingsDialogManager(this, relaxManager);

        // 设置底部导航
        setupBottomNavigation(savedInstanceState != null);
        
        // 注册广播接收器
        registerRelaxedCountUpdateReceiver();
        
        AppConfigManager.initialize(this);
        new Thread(AppConfigManager::refreshConfig).start();

        // 初始化设备信息上报器并上报设备信息
        deviceInfoReporter = new DeviceInfoReporter(this);
        deviceInfoReporter.reportDeviceInfo();

        // 检查缓存并获取云端内容（仅在有 APP 实际使用大模型警示语时发起请求）
        if (new AppSettingsManager(this).isAnyAppUsingModelHintSource()) {
            TextFetcher fetcher = new TextFetcher(this);
            fetcher.fetchLatestText(new TextFetcher.OnTextFetchListener() {
                @Override
                public void onTextFetched(String text) {
                    android.util.Log.d("MainActivity", "提醒文字获取成功");
                }

                @Override
                public void onFetchError(String error) {
                    android.util.Log.w("MainActivity", "云端文字获取失败: " + error);
                }
            });
        }

        alignRelaxedCountToLimit();
    }

    /**
     * 宽松次数上限下调后的一次性对齐。
     *
     * <p>20 点重置把「剩余 1 次」编码成「已用 = 上限 - 1」（见 {@link #performAfterEightPMAction()}），
     * 这个编码绑死了写入时的上限。上限一旦下调，同一份已用次数会被重新翻译成剩余 0 次，
     * 表现为升级当天各卡片突然全部显示 0 次，且当天再也补不回来
     * （剩余为 0 时不满足 20 点重置的 {@code > 1} 条件）。
     *
     * <p>对齐口径与「20 点后最多 1 次」一致：已用次数够到新上限时压到「剩余 1 次」，够不到则不动。
     * 标记 key 带上限值，因此以后每次调整上限都会自动再对齐一轮。
     */
    private void alignRelaxedCountToLimit() {
        MMKV mmkv = MMKV.mmkvWithID("relaxed_count_reset");
        String alignedKey = "limit_aligned_" + CustomApp.MAX_RELAXED_LIMIT_COUNT;
        if (mmkv.getBoolean(alignedKey, false)) {
            return;
        }

        if (relaxManager == null) {
            relaxManager = new RelaxManager(this);
        }
        CustomAppManager customAppManager = CustomAppManager.getInstance();
        for (CustomApp app : customAppManager.getAllApps()) {
            int limit = alignLimitCount(customAppManager, app);
            if (relaxManager.getAppRelaxedCloseCount(app) >= limit) {
                relaxManager.setAppRelaxedCloseCount(app, limit - 1);
                android.util.Log.d("MainActivity",
                        app.getAppName() + " 宽松已用次数按新上限 " + limit + " 对齐为剩余 1 次");
            }
        }

        mmkv.putBoolean(alignedKey, true).commit();
    }

    /**
     * 把该 APP 存量的宽松次数上限钳到当前上限并落库，返回对齐后的上限。
     * 存量值可能来自旧版本的默认值或旧备份，不一起降下来的话，之后打开宽松弹窗才降，
     * 那时对齐已经跑过，用户又会撞上一次剩余 0 次。
     */
    private int alignLimitCount(CustomAppManager customAppManager, CustomApp app) {
        int limit = app.getRelaxedLimitCount();
        int aligned = CustomApp.clampRelaxedLimitCount(limit);
        if (aligned != limit) {
            app.setRelaxedLimitCount(aligned);
            customAppManager.persistAppChange(app);
        }
        return aligned;
    }

    private void setupBottomNavigation(boolean restored) {
        bottomNav = findViewById(R.id.bottom_navigation);
        bottomNav.setOnNavigationItemSelectedListener(item -> {
            FragmentManager fragmentManager = getSupportFragmentManager();
            Fragment selectedFragment = null;
            if (item.getItemId() == R.id.navigation_home) {
                if (homeNav == null) homeNav = new HomeNav();
                selectedFragment = homeNav;
            } else if (item.getItemId() == R.id.navigation_schedule) {
                if (scheduleNav == null) scheduleNav = new ScheduleNav();
                selectedFragment = scheduleNav;
            } else if (item.getItemId() == R.id.navigation_goal) {
                if (goalNav == null) goalNav = new GoalNav();
                selectedFragment = goalNav;
            } else if (item.getItemId() == R.id.navigation_settings) {
                // 每次都新建实例：SettingsNav 的 ActivityResultLauncher 只在首次 attach 时注册，
                // 复用被 replace 销毁过的旧实例会导致 launcher 未注册而崩溃（导出/导入备份）
                selectedFragment = new SettingsNav();
            }
            if (selectedFragment != null) {
                View fragmentContainer = findViewById(R.id.fragment_container);
                boolean hasDetailPage = fragmentManager.getBackStackEntryCount() > 0;
                if (hasDetailPage) {
                    fragmentContainer.setVisibility(View.INVISIBLE);
                    fragmentManager.popBackStackImmediate(
                            null,
                            FragmentManager.POP_BACK_STACK_INCLUSIVE
                    );
                }
                if (hasDetailPage) {
                    fragmentManager.beginTransaction()
                            .setReorderingAllowed(true)
                            .replace(R.id.fragment_container, selectedFragment)
                            .commitNow();
                    fragmentContainer.setVisibility(View.VISIBLE);
                } else {
                    fragmentManager.beginTransaction()
                            .replace(R.id.fragment_container, selectedFragment)
                            .commit();
                }
            }
            return true;
        });
        bottomNav.setOnItemReselectedListener(item -> {
            if (getSupportFragmentManager().getBackStackEntryCount() > 0) {
                getSupportFragmentManager().popBackStack(
                        null,
                        FragmentManager.POP_BACK_STACK_INCLUSIVE
                );
            }
        });
        if (restored && adoptRestoredFragment()) {
            // Activity 重建（如设置壁纸后系统重建）时，FragmentManager 与底栏各自恢复上次的状态，
            // 此处若再铺一次首页，就会变成「底栏高亮更多、内容却是首页」，
            // 且底栏认为更多仍是选中项，再点它只走 reselect 不换页，表现为点击无反应。
            return;
        }

        // 默认显示首页
        if (homeNav == null) homeNav = new HomeNav();
        getSupportFragmentManager().beginTransaction()
            .replace(R.id.fragment_container, homeNav)
            .commit();
        bottomNav.setSelectedItemId(R.id.navigation_home);

    }

    /**
     * 打开二级页面。转场动画与回退栈规则收敛在此，避免各 tab 页各写一套逐渐漂移。
     */
    public void openSubPage(Fragment page) {
        getSupportFragmentManager().beginTransaction()
                .setCustomAnimations(
                        R.anim.slide_in_right,
                        R.anim.slide_out_left,
                        R.anim.slide_in_left,
                        R.anim.slide_out_right
                )
                .replace(R.id.fragment_container, page)
                .addToBackStack(page.getClass().getSimpleName())
                .commit();
    }

    /**
     * 把重建后 FragmentManager 恢复出来的页面接回成员变量，避免下次切换时重复新建。
     *
     * @return 容器里确有恢复出来的页面，调用方无需再铺默认页
     */
    private boolean adoptRestoredFragment() {
        Fragment restored = getSupportFragmentManager().findFragmentById(R.id.fragment_container);
        if (restored instanceof HomeNav) {
            homeNav = (HomeNav) restored;
        } else if (restored instanceof ScheduleNav) {
            scheduleNav = (ScheduleNav) restored;
        } else if (restored instanceof GoalNav) {
            goalNav = (GoalNav) restored;
        }
        return restored != null;
    }

    public void navigateToScheduleTab() {
        if (bottomNav != null) {
            bottomNav.setSelectedItemId(R.id.navigation_schedule);
        }
    }

    private Intent overlaySettingsIntent() {
        Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION);
        intent.setData(Uri.parse("package:" + getPackageName()));
        return intent;
    }

    private Intent accessibilitySettingsIntent() {
        return new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
    }

    private void showOverlayPermissionDialog() {
        String title = "需要悬浮窗权限";
        String message = "悬浮窗用于在支持的 APP 上显示提醒。请在系统设置中允许本应用显示在其他应用上层。";
        showPermissionDialog(title, message, overlaySettingsIntent(), REQUEST_OVERLAY_PERMISSION);
    }

    private void showAccessibilityPermissionDialog() {
        String title = "需要开启无障碍服务";
        String message = "无障碍服务用于检测当前打开的APP。请在系统设置中找到本应用并开启服务。";
        showPermissionDialog(title, message, accessibilitySettingsIntent(), REQUEST_ACCESSIBILITY_PERMISSION);
    }

    private Intent backgroundSettingsIntent() {
        return new Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + getPackageName()));
    }

    private void showPermissionDialog(CharSequence title,
                                      CharSequence message,
                                      Intent settingsIntent,
                                      int requestCode) {
        if (permissionDialog != null && permissionDialog.isShowing()) {
            return;
        }

        permissionDialog = new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("去开启", (dialog, which) ->
                        openPermissionSettings(settingsIntent, requestCode))
                .setNegativeButton("暂不", null)
                .setCancelable(false)
                .create();
        permissionDialog.setOnDismissListener(dialog -> {
            permissionDialog = null;
            refreshHomePermissionStatus();
        });
        DialogAutoDismissController.attachDefault(permissionDialog, this);
        permissionDialog.show();
    }

    private void openPermissionSettings(Intent intent, int requestCode) {
        pendingPermissionRequest = requestCode;
        try {
            startActivityForResult(intent, requestCode);
        } catch (ActivityNotFoundException e) {
            if (requestCode == REQUEST_BACKGROUND_PERMISSION) {
                try {
                    startActivityForResult(
                            new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                            requestCode);
                    return;
                } catch (ActivityNotFoundException fallbackError) {
                    android.util.Log.e(
                            "MainActivity",
                            "无法打开电池优化设置页",
                            fallbackError);
                }
            }
            pendingPermissionRequest = NO_PENDING_PERMISSION_REQUEST;
            android.util.Log.e("MainActivity", "无法打开权限设置页", e);
            UiFeedback.showError(this, "无法打开系统权限设置");
        }
    }

    private boolean initAppLifecycleObserver() {
        if (appLifecycleObserver != null) {
            return false;
        }
        appLifecycleObserver = new AppLifecycleObserver(this);
        return true;
    }

    public void reviewOverlayPermission() {
        showOverlayPermissionDialog();
    }

    public void reviewAccessibilityPermission() {
        showAccessibilityPermissionDialog();
    }

    public void reviewAccessibilityServiceConnection() {
        showPermissionDialog(
                "无障碍服务未连接",
                "系统无障碍开关已开启，但服务当前未运行（可能受系统省电限制或异常退避影响）。请在系统设置中关闭本应用的无障碍服务后再重新开启。",
                accessibilitySettingsIntent(),
                REQUEST_ACCESSIBILITY_PERMISSION);
    }

    public void reviewBackgroundPermission() {
        openPermissionSettings(backgroundSettingsIntent(), REQUEST_BACKGROUND_PERMISSION);
    }

    @Override
    public DialogOutsideDismissCoordinator getDialogOutsideDismissCoordinator() {
        return dialogOutsideDismissCoordinator;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (dialogOutsideDismissCoordinator.consumeTouch(event)) {
            return true;
        }
        return super.dispatchTouchEvent(event);
    }

    private HomeNav resolveActiveHomeNav() {
        Fragment current = getSupportFragmentManager().findFragmentById(R.id.fragment_container);
        if (current instanceof HomeNav) {
            homeNav = (HomeNav) current;
            return homeNav;
        }
        return (homeNav != null && homeNav.isAdded()) ? homeNav : null;
    }

    private void refreshHomePermissionStatus() {
        HomeNav activeHomeNav = resolveActiveHomeNav();
        if (activeHomeNav != null) {
            activeHomeNav.refreshPermissionStatus();
        }
    }

    /**
     * 打开APP时自动引导前两个权限：悬浮窗、无障碍。
     * 未开启则直接跳到对应系统设置页；两者按顺序逐个引导（返回后由 onPostResume 继续下一个）。
     * 每个权限一次启动内最多自动跳一次（guided 标记），用户拒绝也不会被反复拉回设置页。
     */
    private void advanceAutoPermissionGuide() {
        if (pendingPermissionRequest != NO_PENDING_PERMISSION_REQUEST) {
            return;
        }
        if (permissionDialog != null && permissionDialog.isShowing()) {
            return;
        }
        if (!autoOverlayGuided && !PermissionStatus.canDrawOverlays(this)) {
            autoOverlayGuided = true;
            openPermissionSettings(overlaySettingsIntent(), REQUEST_OVERLAY_PERMISSION);
            return;
        }
        if (!autoAccessibilityGuided && !PermissionStatus.isAccessibilityServiceEnabled(this)) {
            autoAccessibilityGuided = true;
            openPermissionSettings(accessibilitySettingsIntent(), REQUEST_ACCESSIBILITY_PERMISSION);
        }
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        if (pendingPermissionRequest != NO_PENDING_PERMISSION_REQUEST) {
            int finishedRequest = pendingPermissionRequest;
            pendingPermissionRequest = NO_PENDING_PERMISSION_REQUEST;
            if (finishedRequest == REQUEST_BACKGROUND_PERMISSION
                    && PermissionStatus.isBackgroundRunningAllowed(this)) {
                UiFeedback.show(this, "设置成功");
            }
            refreshHomePermissionStatus();
        }
        advanceAutoPermissionGuide();
    }

    private void applySystemBarAppearance() {
        boolean lightIcons = AppThemeManager.isDarkThemeActive(this);
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (controller != null) {
            controller.setAppearanceLightStatusBars(!lightIcons);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                controller.setAppearanceLightNavigationBars(!lightIcons);
            }
        }
        DialogAutoDismissController.syncHostTaskDescriptionBackground(
                this, ContextCompat.getColor(this, R.color.bg_page));
    }

    @Override
    protected void onRestart() {
        DialogAutoDismissController.checkActiveControllersForHostReturn();
        super.onRestart();
    }

    @Override
    protected void onStart() {
        super.onStart();
        AppThemeManager.applyNightMode(this);
        if (powerSaveSubscription == null) {
            powerSaveSubscription = PowerSaveModeDetector.registerPowerSaveListener(
                    this,
                    themeSyncHandler,
                    () -> {
                        AppThemeManager.applyNightMode(this);
                        themeSyncHandler.removeCallbacks(delayedThemeSync);
                        themeSyncHandler.postDelayed(delayedThemeSync, 150L);
                    });
        }
    }

    @Override
    protected void onStop() {
        themeSyncHandler.removeCallbacks(delayedThemeSync);
        if (powerSaveSubscription != null) {
            powerSaveSubscription.unregister();
            powerSaveSubscription = null;
        }
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        AppThemeManager.applyNightMode(this);
        applySystemBarAppearance();
        // 每次返回时检查权限状态
        if (PermissionStatus.isAccessibilityServiceEnabled(this)
                && PermissionStatus.canDrawOverlays(this)) {
            initAppLifecycleObserver();
        }
        refreshHomePermissionStatus();
        com.book.mask.floating.FloatService.notifyOwnAppResumed();
        com.book.mask.floating.FloatService.notifySentinelStateRefresh();
        
        // 检测当前时间是否处于晚间宽松额度收敛窗口（20:00 ~ 次日 03:00）
        checkTimeAndPerformAction();
        DialogAutoDismissController.onHostActivityForegroundReady(this);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            DialogAutoDismissController.onHostActivityForegroundReady(this);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putInt(STATE_PENDING_PERMISSION_REQUEST, pendingPermissionRequest);
        outState.putBoolean(STATE_AUTO_OVERLAY_GUIDED, autoOverlayGuided);
        outState.putBoolean(STATE_AUTO_ACCESSIBILITY_GUIDED, autoAccessibilityGuided);
        super.onSaveInstanceState(outState);
    }

    private void registerRelaxedCountUpdateReceiver() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(Const.ACTION_UPDATE_RELAXED_COUNT);
        relaxedCountUpdateReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (Const.ACTION_UPDATE_RELAXED_COUNT.equals(intent.getAction())) {
                    // 通知HomeFragment更新APP卡片显示
                    HomeNav activeHomeNav = resolveActiveHomeNav();
                    if (activeHomeNav != null) {
                        activeHomeNav.updateAppCardsDisplay();
                    }
                }
            }
        };
        ContextCompat.registerReceiver(
                this,
                relaxedCountUpdateReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    /**
     * 检测当前时间是否处于当前额度日的晚间宽松额度收敛窗口（20:00 ~ 次日 03:00）。
     * @return true表示当前处于晚间收敛窗口内，false表示在日间时段（03:00 ~ 19:59）
     */
    private boolean isTimeAfterEightPM() {
        return DateUtils.isInEveningQuotaCapWindow(System.currentTimeMillis());
    }

    /**
     * 检测时间并执行相应操作
     */
    private void checkTimeAndPerformAction() {
        if (isTimeAfterEightPM()) {
            performAfterEightPMAction();
        }
    }

    /**
     * 在晚间收敛窗口（20:00 ~ 次日 03:00）内执行的操作
     * 如果卡片显示的宽松剩余次数>1，则非破坏性收敛为1
     */
    private void performAfterEightPMAction() {
        if (relaxManager == null) {
            relaxManager = new RelaxManager(this);
        }
        // 休闲-宽松：晚间窗口（20:00 ~ 次日 03:00）非破坏性收敛至最多 1 次
        if (leisureTimeManager == null) {
            leisureTimeManager = new LeisureTimeManager(this);
        }
        boolean hasChanges = leisureTimeManager.settleAfterEightPmQuota();

        CustomAppManager customAppManager = CustomAppManager.getInstance();
        List<CustomApp> allApps = customAppManager.getAllApps();
        hasChanges |= relaxManager.settleAfterEightPmForAllApps(allApps);

        // 如果有变更，发送广播通知UI更新
        if (hasChanges) {
            Intent updateIntent = new Intent(Const.ACTION_UPDATE_RELAXED_COUNT)
                    .setPackage(getPackageName());
            sendBroadcast(updateIntent);
            android.util.Log.d("MainActivity", "已完成晚间宽松额度非破坏性结算（20:00 ~ 次日 03:00），通知UI更新");
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        themeSyncHandler.removeCallbacks(delayedThemeSync);
        if (powerSaveSubscription != null) {
            powerSaveSubscription.unregister();
            powerSaveSubscription = null;
        }
        if (permissionDialog != null && permissionDialog.isShowing()) {
            permissionDialog.dismiss();
            permissionDialog = null;
        }
        // 清理设备信息上报器
        if (deviceInfoReporter != null) {
            deviceInfoReporter.release();
            deviceInfoReporter = null;
        }
        // 注销广播接收器
        if (relaxedCountUpdateReceiver != null) {
            unregisterReceiver(relaxedCountUpdateReceiver);
            relaxedCountUpdateReceiver = null;
        }
    }
}
