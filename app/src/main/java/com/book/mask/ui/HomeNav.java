package com.book.mask.ui;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.graphics.Paint;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.style.URLSpan;
import android.text.style.ForegroundColorSpan;
import android.util.Log;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.TextView;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ToggleButton;
import android.view.inputmethod.EditorInfo;
import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.book.mask.MaskApplication;
import com.book.mask.R;
import com.book.mask.personalize.LeisureTimeManager;
import com.book.mask.personalize.RelaxManager;
import com.book.mask.personalize.AppSettingsManager;
import com.book.mask.personalize.AppSettingsSnapshot;
import com.book.mask.personalize.ScheduleManager;
import com.book.mask.util.DateUtils;
import com.book.mask.constant.Const;
import com.book.mask.constant.QuestionConst;
import com.book.mask.config.CustomAppManager;
import com.book.mask.config.CustomApp;
import com.book.mask.floating.FloatService;
import com.book.mask.network.LatestVersionManager;
import com.book.mask.network.TextFetcher;
import com.book.mask.util.ArithmeticUtils;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.android.material.snackbar.Snackbar;

import java.util.List;
import java.util.function.IntConsumer;

public class HomeNav extends Fragment implements
    AppCardAdapter.OnAppCardClickListener,
    AppCardAdapter.OnMonitorToggleListener {
    private static final String TAG = "HomeNav";

    private RelaxManager relaxManager;
    private LeisureTimeManager leisureTimeManager;
    private AppSettingsManager appSettingsManager;
    private SettingsDialogManager settingsDialogManager;
    private CustomAppManager customAppManager;
    private ScheduleManager scheduleManager;

    // APP卡片相关
    private RecyclerView rvAppCards;
    private AppCardAdapter appCardAdapter;
    private ItemTouchHelper itemTouchHelper;
    private boolean isDraggingCard = false;
    private List<CustomApp> allApps; // 包含预定义APP和自定义APP

    // 顶部运行状态与权限合并卡片
    private View statusHeaderView;
    private View statusDotView;
    private TextView statusTitleView;
    private TextView statusSummaryView;
    private ImageView statusChevronView;
    private View statusDetailsView;
    private View rowStatusSchedule;
    private TextView tvStatusScheduleValue;
    private View rowPermOverlay;
    private TextView tvPermOverlayState;
    private View rowPermAccessibility;
    private TextView tvPermAccessibilityState;
    private View rowPermBackground;
    private TextView tvPermBackgroundState;
    private View rowPermAutoStart;
    private TextView tvPermAutoStartState;
    private View rowPermBatteryOpt;
    private TextView tvPermBatteryOptState;
    private Button btnConfirmManualPermissions;
    private boolean userExpandedStatusCard = false;
    private boolean sessionCollapsedUnconfirmedCard = false;
    private Boolean lastRenderedAccessibilityDisconnected = null;
    private int lastRenderedLeisureSeconds = -1;
    private String lastRenderedScheduleSummary = null;

    // 倒计时相关
    private Handler countdownHandler;
    private Runnable countdownRunnable;
    private android.app.AlertDialog appPickerLoadingDialog;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_home, container, false);
        
        // 初始化设置管理器
        relaxManager = new RelaxManager(requireContext());
        leisureTimeManager = new LeisureTimeManager(requireContext());
        appSettingsManager = new AppSettingsManager(requireContext());
        settingsDialogManager = new SettingsDialogManager(requireContext(), relaxManager);
        customAppManager = CustomAppManager.getInstance();
        scheduleManager = new ScheduleManager(requireContext());

        // 设置页的云端最新版本获取
        new Thread(() -> {
            String response = LatestVersionManager.refreshLatestVersion();
            if (response != null) {
                Log.d(TAG, "版本接口响应: " + response);
            } else {
                Log.e(TAG, "最新版本获取失败");
            }
        }).start();

        // 初始化APP列表
        updateAppList();
        
        // 初始化APP卡片RecyclerView
        initAppCards(view);

        View btnAddAppHeader = view.findViewById(R.id.btn_add_app_header);
        if (btnAddAppHeader != null) {
            btnAddAppHeader.setOnClickListener(v -> showAddAppDialog());
        }

        statusHeaderView = view.findViewById(R.id.layout_status_header);
        statusDotView = view.findViewById(R.id.view_status_dot);
        statusTitleView = view.findViewById(R.id.tv_status_title);
        statusSummaryView = view.findViewById(R.id.tv_status_summary);
        statusChevronView = view.findViewById(R.id.iv_status_chevron);
        statusDetailsView = view.findViewById(R.id.layout_status_details);
        rowStatusSchedule = view.findViewById(R.id.row_status_schedule);
        tvStatusScheduleValue = view.findViewById(R.id.tv_status_schedule_value);
        rowPermOverlay = view.findViewById(R.id.row_perm_overlay);
        tvPermOverlayState = view.findViewById(R.id.tv_perm_overlay_state);
        rowPermAccessibility = view.findViewById(R.id.row_perm_accessibility);
        tvPermAccessibilityState = view.findViewById(R.id.tv_perm_accessibility_state);
        rowPermBackground = view.findViewById(R.id.row_perm_background);
        tvPermBackgroundState = view.findViewById(R.id.tv_perm_background_state);
        rowPermAutoStart = view.findViewById(R.id.row_perm_autostart);
        tvPermAutoStartState = view.findViewById(R.id.tv_perm_autostart_state);
        rowPermBatteryOpt = view.findViewById(R.id.row_perm_battery_opt);
        tvPermBatteryOptState = view.findViewById(R.id.tv_perm_battery_opt_state);
        btnConfirmManualPermissions = view.findViewById(R.id.btn_confirm_manual_permissions);

        if (statusHeaderView != null) {
            statusHeaderView.setOnClickListener(v -> {
                if (!isRequiredPermissionsHealthy()) {
                    return;
                }
                if (appSettingsManager != null
                        && !appSettingsManager.areManualKeepAlivePermissionsConfirmed()) {
                    sessionCollapsedUnconfirmedCard = !sessionCollapsedUnconfirmedCard;
                    applyStatusDetailsVisibility(true, !sessionCollapsedUnconfirmedCard, true);
                    return;
                }
                userExpandedStatusCard = !userExpandedStatusCard;
                applyStatusDetailsVisibility(true, userExpandedStatusCard, true);
            });
        }
        if (rowStatusSchedule != null) {
            rowStatusSchedule.setOnClickListener(v -> {
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).navigateToScheduleTab();
                }
            });
        }
        if (rowPermBackground != null) {
            rowPermBackground.setOnClickListener(v -> showBackgroundRunDialog());
        }
        if (rowPermAutoStart != null) {
            rowPermAutoStart.setOnClickListener(v -> showAutoStartDialog());
        }
        if (btnConfirmManualPermissions != null) {
            btnConfirmManualPermissions.setOnClickListener(v -> {
                if (appSettingsManager != null) {
                    appSettingsManager.confirmAllManualKeepAlivePermissions();
                }
                userExpandedStatusCard = false;
                sessionCollapsedUnconfirmedCard = false;
                refreshPermissionStatus();
            });
        }

        refreshPermissionStatus();

        return view;
    }

    private boolean isRequiredPermissionsHealthy() {
        if (!isAdded()) {
            return false;
        }
        boolean overlayAllowed = PermissionStatus.canDrawOverlays(requireContext());
        boolean accessibilityEnabled = PermissionStatus.isAccessibilityServiceEnabled(requireContext());
        boolean accessibilityDisconnected = isAccessibilityServiceDisconnected(accessibilityEnabled);
        return overlayAllowed && accessibilityEnabled && !accessibilityDisconnected;
    }

    private void applyStatusDetailsVisibility(boolean permissionsHealthy, boolean expanded, boolean animate) {
        if (statusDetailsView != null) {
            statusDetailsView.setVisibility(expanded ? View.VISIBLE : View.GONE);
        }
        if (statusChevronView != null) {
            statusChevronView.setVisibility(permissionsHealthy ? View.VISIBLE : View.INVISIBLE);
            float targetRotation = expanded ? 90f : 0f;
            statusChevronView.animate().cancel();
            if (animate) {
                statusChevronView.animate()
                        .rotation(targetRotation)
                        .setDuration(160L)
                        .start();
            } else {
                statusChevronView.setRotation(targetRotation);
            }
        }
    }

    private int countEnabledApps() {
        if (allApps == null || relaxManager == null) {
            return 0;
        }
        int count = 0;
        for (CustomApp app : allApps) {
            if (app != null && app.getPackageName() != null
                    && relaxManager.shouldMonitorApp(app.getPackageName())) {
                count++;
            }
        }
        return count;
    }

    private void setStatusDotColor(int color) {
        if (statusDotView != null) {
            ViewCompat.setBackgroundTintList(statusDotView, ColorStateList.valueOf(color));
        }
    }

    private void bindPermissionRow(
            @Nullable View row,
            @Nullable TextView stateView,
            String text,
            int textColor,
            @Nullable View.OnClickListener clickListener) {
        if (stateView != null) {
            stateView.setText(text);
            stateView.setTextColor(textColor);
        }
        if (row != null) {
            row.setOnClickListener(clickListener);
            row.setClickable(clickListener != null);
            row.setFocusable(clickListener != null);
        }
    }

    private boolean isAccessibilityServiceDisconnected(boolean accessibilityEnabled) {
        return accessibilityEnabled
                && !FloatService.isServiceRunning()
                && SystemClock.elapsedRealtime() - MaskApplication.getProcessStartElapsedMs()
                        >= Const.SERVICE_CONNECT_GRACE_MS;
    }

    public void refreshPermissionStatus() {
        if (!isAdded() || statusTitleView == null || statusSummaryView == null) {
            return;
        }

        Context context = requireContext();
        long now = System.currentTimeMillis();
        boolean overlayAllowed = PermissionStatus.canDrawOverlays(context);
        boolean accessibilityEnabled = PermissionStatus.isAccessibilityServiceEnabled(context);
        boolean accessibilityDisconnected = isAccessibilityServiceDisconnected(accessibilityEnabled);
        boolean coreHealthy = overlayAllowed && accessibilityEnabled && !accessibilityDisconnected;
        boolean backgroundConfirmed = appSettingsManager != null
                && appSettingsManager.isBackgroundRunConfirmed();
        boolean autoStartConfirmed = appSettingsManager != null
                && appSettingsManager.isAutoStartConfirmed();
        boolean manualConfirmed = backgroundConfirmed && autoStartConfirmed;
        boolean batteryOptIgnored = PermissionStatus.isBackgroundRunningAllowed(context);

        String scheduleSummary = scheduleManager != null
                ? scheduleManager.formatHomeScheduleSummary(now)
                : "全天生效";
        boolean scheduleActive = scheduleManager == null
                || !scheduleManager.isEffectiveScheduleModeEnabled()
                || scheduleManager.isAntiAddictionActiveAt(now);
        long leisureRemainingMs = leisureTimeManager != null
                ? leisureTimeManager.getMaxLeisureTimeRemainingMillis()
                : 0L;
        boolean leisureActive = leisureRemainingMs > 0L;
        int leisureSeconds = leisureActive ? (int) (leisureRemainingMs / 1000L) : -1;
        int enabledAppCount = countEnabledApps();

        lastRenderedAccessibilityDisconnected = accessibilityDisconnected;
        lastRenderedLeisureSeconds = leisureSeconds;
        lastRenderedScheduleSummary = scheduleSummary;

        int colorSuccess = ContextCompat.getColor(context, R.color.provider_status_success);
        int colorDotActive = ContextCompat.getColor(context, R.color.status_dot_active);
        int colorDanger = ContextCompat.getColor(context, R.color.status_danger);
        int colorWarning = ContextCompat.getColor(context, R.color.status_warning);
        int colorSecondary = ContextCompat.getColor(context, R.color.text_secondary);
        int colorLink = ContextCompat.getColor(context, R.color.text_link);

        if (!coreHealthy) {
            userExpandedStatusCard = false;
            sessionCollapsedUnconfirmedCard = false;
            setStatusDotColor(colorDanger);
            if (!overlayAllowed && !accessibilityEnabled) {
                statusTitleView.setText("权限待开启");
                statusSummaryView.setText("需开启悬浮窗与无障碍服务");
            } else if (!overlayAllowed) {
                statusTitleView.setText("悬浮窗权限未开启");
                statusSummaryView.setText("请在下方开启以正常显示提醒遮罩");
            } else if (!accessibilityEnabled) {
                statusTitleView.setText("无障碍服务未开启");
                statusSummaryView.setText("请在下方开启以检测目标应用");
            } else {
                statusTitleView.setText("无障碍服务未连接");
                statusSummaryView.setText("多因后台受限被系统断开，请重开并检查后台设置");
            }
            if (rowStatusSchedule != null) {
                rowStatusSchedule.setVisibility(View.GONE);
            }
            if (btnConfirmManualPermissions != null) {
                btnConfirmManualPermissions.setVisibility(View.GONE);
            }
            applyStatusDetailsVisibility(false, true, false);
        } else if (!manualConfirmed) {
            setStatusDotColor(colorWarning);
            if (!backgroundConfirmed && !autoStartConfirmed) {
                statusTitleView.setText("请确认后台与自启权限");
                statusSummaryView.setText("未开启后台活动易被系统清理导致失效");
                if (btnConfirmManualPermissions != null) {
                    btnConfirmManualPermissions.setText("我已开启后台与自启，收起");
                }
            } else if (!backgroundConfirmed) {
                statusTitleView.setText("请确认允许后台活动");
                statusSummaryView.setText("避免切后台或锁屏后防沉迷服务被冻结");
                if (btnConfirmManualPermissions != null) {
                    btnConfirmManualPermissions.setText("我已开启允许后台活动，收起");
                }
            } else {
                statusTitleView.setText("请确认开机自启权限");
                statusSummaryView.setText("重启手机或系统清理后可自动恢复保护");
                if (btnConfirmManualPermissions != null) {
                    btnConfirmManualPermissions.setText("我已开启开机自启，收起");
                }
            }
            if (rowStatusSchedule != null) {
                rowStatusSchedule.setVisibility(View.GONE);
            }
            if (btnConfirmManualPermissions != null) {
                btnConfirmManualPermissions.setVisibility(View.VISIBLE);
            }
            applyStatusDetailsVisibility(true, !sessionCollapsedUnconfirmedCard, false);
        } else {
            if (!scheduleActive) {
                setStatusDotColor(colorWarning);
                statusTitleView.setText("当前为非防沉迷时段");
                statusSummaryView.setText("已开启 " + enabledAppCount + " 个应用 · " + scheduleSummary);
            } else if (leisureActive) {
                setStatusDotColor(colorWarning);
                statusTitleView.setText("免答题生效中");
                statusSummaryView.setText(
                        "剩余 " + DateUtils.formatRemainingTime(leisureRemainingMs) + " · " + scheduleSummary);
            } else if (enabledAppCount == 0) {
                setStatusDotColor(colorWarning);
                statusTitleView.setText("暂未开启应用监测");
                statusSummaryView.setText("点击下方开关开启保护 · " + scheduleSummary);
            } else {
                setStatusDotColor(colorDotActive);
                statusTitleView.setText("防沉迷保护中");
                statusSummaryView.setText("已开启 " + enabledAppCount + " 个应用 · " + scheduleSummary);
            }
            if (rowStatusSchedule != null) {
                rowStatusSchedule.setVisibility(View.VISIBLE);
            }
            if (btnConfirmManualPermissions != null) {
                btnConfirmManualPermissions.setVisibility(View.GONE);
            }
            applyStatusDetailsVisibility(true, userExpandedStatusCard, false);
        }

        if (tvStatusScheduleValue != null) {
            tvStatusScheduleValue.setText(scheduleSummary + " ›");
        }

        bindPermissionRow(
                rowPermOverlay,
                tvPermOverlayState,
                overlayAllowed ? "已开启" : "去开启 ›",
                overlayAllowed ? colorSuccess : colorDanger,
                overlayAllowed ? null : v -> {
                    if (getActivity() instanceof MainActivity) {
                        ((MainActivity) getActivity()).reviewOverlayPermission();
                    }
                });

        if (!accessibilityEnabled) {
            bindPermissionRow(
                    rowPermAccessibility,
                    tvPermAccessibilityState,
                    "去开启 ›",
                    colorDanger,
                    v -> {
                        if (getActivity() instanceof MainActivity) {
                            ((MainActivity) getActivity()).reviewAccessibilityPermission();
                        }
                    });
        } else if (accessibilityDisconnected) {
            bindPermissionRow(
                    rowPermAccessibility,
                    tvPermAccessibilityState,
                    "未连接，去重开 ›",
                    colorDanger,
                    v -> {
                        if (getActivity() instanceof MainActivity) {
                            ((MainActivity) getActivity()).reviewAccessibilityServiceConnection();
                        }
                    });
        } else {
            bindPermissionRow(
                    rowPermAccessibility,
                    tvPermAccessibilityState,
                    "已连接",
                    colorSuccess,
                    null);
        }

        if (tvPermBackgroundState != null) {
            tvPermBackgroundState.setText(backgroundConfirmed ? "已确认 · 查看 ›" : "必设 · 去设置 ›");
            tvPermBackgroundState.setTextColor(backgroundConfirmed ? colorSecondary : colorWarning);
        }
        if (tvPermAutoStartState != null) {
            tvPermAutoStartState.setText(autoStartConfirmed ? "已确认 · 查看 ›" : "重要 · 去设置 ›");
            tvPermAutoStartState.setTextColor(autoStartConfirmed ? colorSecondary : colorWarning);
        }
        bindPermissionRow(
                rowPermBatteryOpt,
                tvPermBatteryOptState,
                batteryOptIgnored ? "已开启" : "去开启 ›",
                batteryOptIgnored ? colorSuccess : colorLink,
                batteryOptIgnored ? null : v -> {
                    if (getActivity() instanceof MainActivity) {
                        ((MainActivity) getActivity()).reviewBackgroundPermission();
                    }
                });
    }

    private void showBackgroundRunDialog() {
        if (!isAdded()) {
            return;
        }
        boolean confirmed = appSettingsManager != null
                && appSettingsManager.isBackgroundRunConfirmed();
        String linkText = getString(R.string.blog_link_text);
        SpannableStringBuilder message = new SpannableStringBuilder()
                .append("1、该权限很重要，不设置可能导致无障碍也异常；\n")
                .append("2、不同手机设置它的方式不同，可自行了解，或参考");
        int linkStart = message.length();
        message.append(linkText)
                .append("；\n");
        int noteStart = message.length();
        message.append("3、某些场景该权限可能被重置，或需手动重设它，如：手机系统升级引起的重启，卸载重装本 APP");
        message.setSpan(
                new URLSpan(getString(R.string.install_troubleshooting_url)),
                linkStart,
                linkStart + linkText.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        message.setSpan(
                new ForegroundColorSpan(ContextCompat.getColor(requireContext(), R.color.text_tertiary)),
                noteStart,
                message.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        showPermissionGuideDialog(
                "允许后台活动",
                message,
                confirmed,
                () -> {
                    if (appSettingsManager != null) {
                        appSettingsManager.setBackgroundRunConfirmed(true);
                        if (appSettingsManager.areManualKeepAlivePermissionsConfirmed()) {
                            userExpandedStatusCard = false;
                            sessionCollapsedUnconfirmedCard = false;
                        }
                    }
                    refreshPermissionStatus();
                });
    }

    private void showAutoStartDialog() {
        if (!isAdded()) {
            return;
        }
        boolean confirmed = appSettingsManager != null
                && appSettingsManager.isAutoStartConfirmed();
        String linkText = getString(R.string.blog_link_text);
        SpannableStringBuilder message = new SpannableStringBuilder()
                .append("1、开启后，手机重启或系统深度清理时才能自动恢复防沉迷服务；\n")
                .append("2、可在应用详情页或手机管家「自启动管理」中开启，也可参考");
        int linkStart = message.length();
        message.append(linkText)
                .append("；\n");
        int noteStart = message.length();
        message.append("3、部分系统升级或卸载重装后可能重置该开关，届时请重新检查");
        message.setSpan(
                new URLSpan(getString(R.string.install_troubleshooting_url)),
                linkStart,
                linkStart + linkText.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        message.setSpan(
                new ForegroundColorSpan(ContextCompat.getColor(requireContext(), R.color.text_tertiary)),
                noteStart,
                message.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        showPermissionGuideDialog(
                "开机自启",
                message,
                confirmed,
                () -> {
                    if (appSettingsManager != null) {
                        appSettingsManager.setAutoStartConfirmed(true);
                        if (appSettingsManager.areManualKeepAlivePermissionsConfirmed()) {
                            userExpandedStatusCard = false;
                            sessionCollapsedUnconfirmedCard = false;
                        }
                    }
                    refreshPermissionStatus();
                });
    }

    private void showPermissionGuideDialog(
            String title,
            CharSequence message,
            boolean alreadyConfirmed,
            Runnable onConfirm) {
        TextView messageView = new TextView(requireContext());
        int padding = (int) (20 * getResources().getDisplayMetrics().density);
        messageView.setPadding(padding, padding, padding, padding);
        messageView.setTextSize(15);
        messageView.setLineSpacing(0, 1.35f);
        messageView.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary));
        messageView.setLinkTextColor(ContextCompat.getColor(requireContext(), R.color.text_link));
        messageView.setText(message);
        messageView.setMovementMethod(LinkMovementMethod.getInstance());
        messageView.setLinksClickable(true);

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(requireContext())
                .setView(messageView)
                .setNegativeButton("去应用详情", (dialog, which) -> {
                    if (getActivity() instanceof MainActivity) {
                        ((MainActivity) getActivity()).openAppDetailsSettings();
                    }
                })
                .setPositiveButton(alreadyConfirmed ? "知道了" : "我已设置", (dialog, which) -> {
                    if (!alreadyConfirmed && onConfirm != null) {
                        onConfirm.run();
                    }
                });
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(builder, title);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
    }

    private void showAddAppDialog() {
        View dialogView = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_add_app, null);

        TextInputEditText etTargetWord = dialogView.findViewById(R.id.et_target_word);
        TextInputEditText etRelaxedLimitCount = dialogView.findViewById(R.id.et_relaxed_limit_count);
        TextInputLayout targetWordLayout = dialogView.findViewById(R.id.layout_target_word);
        TextInputLayout relaxedLimitCountLayout =
                dialogView.findViewById(R.id.layout_relaxed_limit_count);
        ImageView ivSelectedIcon = dialogView.findViewById(R.id.iv_selected_icon);
        TextView tvSelectedName = dialogView.findViewById(R.id.tv_selected_name);
        TextView tvSelectedPackage = dialogView.findViewById(R.id.tv_selected_package);
        View layoutSelectedApp = dialogView.findViewById(R.id.layout_selected_app);
        Button btnCancel = dialogView.findViewById(R.id.btn_cancel);
        Button btnSave = dialogView.findViewById(R.id.btn_save);
        Button btnPickInstalledApp = dialogView.findViewById(R.id.btn_pick_installed_app);

        // 已选应用（通过“从已安装 APP 选择”得到），保存前必须已选择
        final InstalledAppInfo[] selectedApp = {null};

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(requireContext())
                .setView(dialogView);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosableCentered(builder, "添加新 APP");

        btnCancel.setOnClickListener(v -> dialog.dismiss());

        btnPickInstalledApp.setOnClickListener(v -> showInstalledAppPicker(installedApp -> {
            selectedApp[0] = installedApp;
            ivSelectedIcon.setImageDrawable(installedApp.icon);
            tvSelectedName.setText(installedApp.label);
            tvSelectedPackage.setText(installedApp.packageName);
            layoutSelectedApp.setVisibility(View.VISIBLE);
        }));

        btnSave.setOnClickListener(v -> {
            String targetWord = etTargetWord.getText().toString().trim();
            String relaxedLimitCountStr = etRelaxedLimitCount.getText().toString().trim();

            targetWordLayout.setError(null);
            relaxedLimitCountLayout.setError(null);

            // 逐项校验，所有未填写/非法字段一次性全部提示，而非只提示第一个
            boolean valid = true;

            if (targetWord.isEmpty()) {
                showInputError(targetWordLayout, etTargetWord, "请输入屏蔽关键词");
                valid = false;
            }

            int relaxedLimitCount = 1;
            if (!relaxedLimitCountStr.isEmpty()) {
                try {
                    relaxedLimitCount = Integer.parseInt(relaxedLimitCountStr);
                    if (relaxedLimitCount < 1
                            || relaxedLimitCount > CustomApp.MAX_RELAXED_LIMIT_COUNT) {
                        showInputError(
                                relaxedLimitCountLayout,
                                etRelaxedLimitCount,
                                "请输入 1-" + CustomApp.MAX_RELAXED_LIMIT_COUNT + " 之间的数字");
                        valid = false;
                    }
                } catch (NumberFormatException e) {
                    showInputError(
                            relaxedLimitCountLayout,
                            etRelaxedLimitCount,
                            "请输入有效的数字");
                    valid = false;
                }
            }

            if (selectedApp[0] == null) {
                UiFeedback.show(requireContext(), "请先从已安装 APP 中选择一个 APP");
                valid = false;
            }

            if (!valid) {
                return;
            }

            // 保存新APP
            boolean success = customAppManager.addCustomApp(
                    selectedApp[0].label, selectedApp[0].packageName, targetWord, relaxedLimitCount);
            if (success) {
                dialog.dismiss();
                UiFeedback.show(requireContext(), "APP 添加成功");
                // 新增 APP 默认开启监测，卡片右上角开关随之置为打开
                relaxManager.setAppMonitoringEnabled(selectedApp[0].packageName, true);
                // 更新APP列表和卡片显示
                updateAppList();
                if (appCardAdapter != null) {
                    appCardAdapter.updateData(allApps);
                }
                refreshPermissionStatus();
            } else {
                UiFeedback.show(requireContext(), "该应用无效或已添加，请重新选择");
            }
        });

        dialog.show();
    }

    /**
     * 已安装 APP 信息（用于“从已安装 APP 选择”选择器）
     */
    private static class InstalledAppInfo {
        final String label;
        final String packageName;
        final android.graphics.drawable.Drawable icon;

        InstalledAppInfo(String label, String packageName, android.graphics.drawable.Drawable icon) {
            this.label = label;
            this.packageName = packageName;
            this.icon = icon;
        }
    }

    /**
     * 弹出已安装 APP 选择器：先显示加载动画，在后台线程读取应用列表，加载完成后展示列表。
     * 已添加过的应用与本应用自身不出现在列表中。
     */
    private void dismissAppPickerLoadingDialog() {
        if (appPickerLoadingDialog != null) {
            try {
                if (appPickerLoadingDialog.isShowing()) {
                    appPickerLoadingDialog.dismiss();
                }
            } catch (RuntimeException ignored) {
            }
            appPickerLoadingDialog = null;
        }
    }

    private void showInstalledAppPicker(java.util.function.Consumer<InstalledAppInfo> onPicked) {
        dismissAppPickerLoadingDialog();
        final Context appContext = requireContext().getApplicationContext();
        final java.util.Set<String> existingPackages =
                new java.util.HashSet<>(customAppManager.getCurrentAppOrderPackages());
        View loadingView = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_loading, null);
        android.app.AlertDialog loadingDialog = new android.app.AlertDialog.Builder(requireContext())
                .setView(loadingView)
                .setCancelable(false)
                .create();
        appPickerLoadingDialog = loadingDialog;
        loadingDialog.show();

        Handler mainHandler = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            List<InstalledAppInfo> allInstalled = loadInstalledApps(appContext, existingPackages);
            mainHandler.post(() -> {
                dismissAppPickerLoadingDialog();
                // Fragment 已脱离或 Activity 正在销毁时不再操作 UI
                if (!isAdded()
                        || getActivity() == null
                        || getActivity().isFinishing()
                        || getActivity().isDestroyed()) {
                    return;
                }
                if (allInstalled.isEmpty()) {
                    UiFeedback.show(requireContext(), "未获取到可选择的应用");
                    return;
                }
                displayInstalledAppPicker(allInstalled, onPicked);
            });
        }).start();
    }

    /**
     * 展示已加载好的应用列表（带名称/包名搜索过滤），选中后回调。
     */
    private void displayInstalledAppPicker(
            List<InstalledAppInfo> allInstalled,
            java.util.function.Consumer<InstalledAppInfo> onPicked) {
        View pickerView = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_app_picker, null);
        EditText etFilter = pickerView.findViewById(R.id.et_app_filter);
        android.widget.GridView gridView = pickerView.findViewById(R.id.lv_installed_apps);

        final List<InstalledAppInfo> shown = new java.util.ArrayList<>(allInstalled);
        android.widget.BaseAdapter adapter = new android.widget.BaseAdapter() {
            @Override
            public int getCount() {
                return shown.size();
            }

            @Override
            public Object getItem(int position) {
                return shown.get(position);
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View row = convertView;
                if (row == null) {
                    row = LayoutInflater.from(requireContext())
                            .inflate(R.layout.item_app_picker, parent, false);
                }
                InstalledAppInfo item = shown.get(position);
                ImageView ivIcon = row.findViewById(R.id.iv_app_icon);
                TextView tvLabel = row.findViewById(R.id.tv_app_label);
                TextView tvPackage = row.findViewById(R.id.tv_app_package);
                ivIcon.setImageDrawable(item.icon);
                tvLabel.setText(item.label);
                tvPackage.setText(item.packageName);
                return row;
            }
        };
        gridView.setAdapter(adapter);

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(requireContext())
                .setView(pickerView)
                .setNegativeButton("取消", null);
        android.app.AlertDialog pickerDialog = DialogHeaderHelper.createClosableCentered(builder, "选择已安装 APP");

        gridView.setOnItemClickListener((parent, view, position, id) -> {
            InstalledAppInfo picked = shown.get(position);
            pickerDialog.dismiss();
            onPicked.accept(picked);
        });

        etFilter.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                String keyword = s.toString().trim().toLowerCase();
                shown.clear();
                if (keyword.isEmpty()) {
                    shown.addAll(allInstalled);
                } else {
                    for (InstalledAppInfo info : allInstalled) {
                        if (info.label.toLowerCase().contains(keyword)
                                || info.packageName.toLowerCase().contains(keyword)) {
                            shown.add(info);
                        }
                    }
                }
                adapter.notifyDataSetChanged();
            }
        });

        pickerDialog.show();
    }

    /**
     * 读取系统中可启动的应用列表，排除本应用及已添加过的应用，按名称排序。
     */
    private List<InstalledAppInfo> loadInstalledApps(
            Context appContext,
            java.util.Set<String> existingPackages) {
        List<InstalledAppInfo> result = new java.util.ArrayList<>();
        android.content.pm.PackageManager pm = appContext.getPackageManager();
        android.content.Intent launcherIntent =
                new android.content.Intent(android.content.Intent.ACTION_MAIN)
                        .addCategory(android.content.Intent.CATEGORY_LAUNCHER);
        List<android.content.pm.ResolveInfo> resolved =
                pm.queryIntentActivities(launcherIntent, 0);
        String ownPackage = appContext.getPackageName();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (android.content.pm.ResolveInfo info : resolved) {
            if (info.activityInfo == null) continue;
            String pkg = info.activityInfo.packageName;
            if (pkg == null || pkg.equals(ownPackage)) continue;
            if (!seen.add(pkg)) continue;
            if (existingPackages.contains(pkg)) continue;
            String label = info.loadLabel(pm).toString();
            android.graphics.drawable.Drawable icon = info.loadIcon(pm);
            result.add(new InstalledAppInfo(label, pkg, icon));
        }
        java.util.Collections.sort(result,
                (a, b) -> a.label.compareToIgnoreCase(b.label));
        return result;
    }

    private void updateAppList() {
        // 获取所有APP（预定义 + 自定义）
        allApps = new java.util.ArrayList<>();
        
        // 添加所有APP（包括预定义和自定义）
        allApps.addAll(customAppManager.getAllApps());
    }

    private void initAppCards(View view) {
        rvAppCards = view.findViewById(R.id.rv_app_cards);
        android.util.Log.d("HomeFragment", "RecyclerView找到: " + (rvAppCards != null));
        
        if (rvAppCards != null) {
            // 使用GridLayoutManager实现两列布局；禁用内部纵向滚动，避免与外层ScrollView抢夺触摸拦截
            androidx.recyclerview.widget.GridLayoutManager layoutManager =
                    new androidx.recyclerview.widget.GridLayoutManager(requireContext(), 2) {
                        @Override
                        public boolean canScrollVertically() {
                            return false;
                        }
                    };
            rvAppCards.setLayoutManager(layoutManager);
            if (rvAppCards.getItemAnimator() instanceof androidx.recyclerview.widget.SimpleItemAnimator) {
                ((androidx.recyclerview.widget.SimpleItemAnimator) rvAppCards.getItemAnimator())
                        .setSupportsChangeAnimations(false);
            }
            appCardAdapter = new AppCardAdapter(allApps, relaxManager, this, this);
            rvAppCards.setAdapter(appCardAdapter);
            rvAppCards.setClipChildren(false);
            rvAppCards.setClipToPadding(false);

            itemTouchHelper = new ItemTouchHelper(new ItemTouchHelper.Callback() {
                private boolean orderChangedDuringDrag = false;

                @Override
                public boolean isItemViewSwipeEnabled() {
                    return false;
                }

                @Override
                public int getMovementFlags(
                        @NonNull RecyclerView recyclerView,
                        @NonNull RecyclerView.ViewHolder viewHolder) {
                    if (appCardAdapter == null
                            || !(viewHolder instanceof AppCardAdapter.AppCardViewHolder)) {
                        return makeMovementFlags(0, 0);
                    }
                    int dragFlags = ItemTouchHelper.UP
                            | ItemTouchHelper.DOWN
                            | ItemTouchHelper.LEFT
                            | ItemTouchHelper.RIGHT;
                    return makeMovementFlags(dragFlags, 0);
                }

                @Override
                public boolean canDropOver(
                        @NonNull RecyclerView recyclerView,
                        @NonNull RecyclerView.ViewHolder current,
                        @NonNull RecyclerView.ViewHolder target) {
                    return target instanceof AppCardAdapter.AppCardViewHolder;
                }

                @Override
                public boolean onMove(
                        @NonNull RecyclerView recyclerView,
                        @NonNull RecyclerView.ViewHolder viewHolder,
                        @NonNull RecyclerView.ViewHolder target) {
                    if (appCardAdapter == null
                            || !(target instanceof AppCardAdapter.AppCardViewHolder)) {
                        return false;
                    }
                    boolean moved = appCardAdapter.moveItem(
                            viewHolder.getAdapterPosition(),
                            target.getAdapterPosition());
                    if (moved) {
                        orderChangedDuringDrag = true;
                    }
                    return moved;
                }

                @Override
                public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                }

                @Override
                public void onSelectedChanged(
                        @Nullable RecyclerView.ViewHolder viewHolder,
                        int actionState) {
                    super.onSelectedChanged(viewHolder, actionState);
                    if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
                        isDraggingCard = true;
                        orderChangedDuringDrag = false;
                        viewHolder.itemView.setPressed(false);
                        viewHolder.itemView.performHapticFeedback(
                                HapticFeedbackConstants.LONG_PRESS);
                        viewHolder.itemView.animate()
                                .scaleX(1.04f)
                                .scaleY(1.04f)
                                .alpha(0.92f)
                                .setDuration(120)
                                .start();
                        viewHolder.itemView.setTranslationZ(dp(8));
                    }
                }

                @Override
                public void clearView(
                        @NonNull RecyclerView recyclerView,
                        @NonNull RecyclerView.ViewHolder viewHolder) {
                    super.clearView(recyclerView, viewHolder);
                    viewHolder.itemView.animate().cancel();
                    viewHolder.itemView.setScaleX(1f);
                    viewHolder.itemView.setScaleY(1f);
                    viewHolder.itemView.setAlpha(1f);
                    viewHolder.itemView.setTranslationZ(0f);
                    isDraggingCard = false;
                    if (orderChangedDuringDrag && appCardAdapter != null) {
                        orderChangedDuringDrag = false;
                        customAppManager.updateAppOrderFromApps(appCardAdapter.getApps());
                    }
                    if (appCardAdapter != null) {
                        appCardAdapter.refreshCountdowns();
                    }
                }
            });
            itemTouchHelper.attachToRecyclerView(rvAppCards);
        }
    }

    @Override
    public void onAppCardClick(CustomApp app) {
        // 显示APP设置弹窗
        showConfigDialogForApp(app);
    }

    @Override
    public void onMonitorToggle(CustomApp app, boolean isEnabled) {
        // 处理监测开关状态变化
        String packageName = getPackageName(app);
        if (packageName != null) {
            // 如果要关闭屏蔽，需要算术题验证
            if (!isEnabled) {
                showMathChallengeForMonitorToggle(app, packageName);
            } else {
                // 开启监测直接执行
                relaxManager.setAppMonitoringEnabled(packageName, isEnabled);
                if (appCardAdapter != null) {
                    appCardAdapter.notifyAppChanged(packageName);
                }
                refreshPermissionStatus();
                android.util.Log.d("HomeFragment", "监测开关状态改变: " + packageName + " = " + isEnabled);
                
                // 显示提示
                String status = isEnabled ? "已开启监测" : "已关闭屏蔽";
                UiFeedback.show(requireContext(), status);
            }
        }
    }

    private String getPackageName(CustomApp app) {
        return app.getPackageName();
    }

    private String getAppName(CustomApp app) {
        return app.getAppName();
    }

    private boolean isWechat(CustomApp app) {
        return app != null
                && CustomAppManager.WECHAT_PACKAGE.equals(app.getPackageName());
    }

    private String getBlockSettingLabel(CustomApp app) {
        return isWechat(app) ? "答题解锁" : "全局屏蔽";
    }

    private void showConfigDialogForApp(CustomApp app) {
        View dialogView = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_time_setting, null);

        TextView globalBlockLabel = dialogView.findViewById(R.id.tv_global_block_label);
        ToggleButton globalBlockToggle = dialogView.findViewById(R.id.toggle_global_block);
        ImageView globalBlockHelp = dialogView.findViewById(R.id.iv_global_block_help);
        View blockSetting = dialogView.findViewById(R.id.layout_block_setting);
        View strictIntervalSetting = dialogView.findViewById(R.id.layout_strict_interval_setting);
        View relaxedIntervalSetting = dialogView.findViewById(R.id.layout_relaxed_interval_setting);
        TextView blockSettingValue = dialogView.findViewById(R.id.tv_block_setting_value);
        View wechatUnblockDelaySetting =
                dialogView.findViewById(R.id.layout_wechat_unblock_delay_setting);
        TextView wechatUnblockDelayValue =
                dialogView.findViewById(R.id.tv_wechat_unblock_delay_value);
        TextView strictIntervalValue = dialogView.findViewById(R.id.tv_strict_interval_value);
        TextView relaxedIntervalValue = dialogView.findViewById(R.id.tv_relaxed_interval_value);
        TextView relaxedRemainingCount = dialogView.findViewById(R.id.tv_relaxed_remaining_count);
        TextView floatingTextSourceValue = dialogView.findViewById(R.id.tv_floating_text_source_value);
        View floatingTextSourceSetting =
                dialogView.findViewById(R.id.layout_floating_text_source_setting);
        View floatingSizeSetting = dialogView.findViewById(R.id.layout_floating_size_setting);
        View deleteCustomAppSection = dialogView.findViewById(R.id.layout_delete_custom_app_section);
        Button btnDeleteCustomApp = dialogView.findViewById(R.id.btn_delete_custom_app);
        TextView wechatSpecialNote = dialogView.findViewById(R.id.tv_wechat_special_note);

        boolean wechat = isWechat(app);
        wechatSpecialNote.setVisibility(wechat ? View.VISIBLE : View.GONE);
        globalBlockLabel.setText(getBlockSettingLabel(app));
        Runnable onGlobalBlockChanged = null;
        if (wechat) {
            TextView blockSettingLabel = dialogView.findViewById(R.id.tv_block_setting_label);
            blockSettingLabel.setText(R.string.wechat_block_delay_label);
            blockSettingValue.setText(getWechatBlockDelayText());
            blockSetting.setOnClickListener(v -> showWechatBlockDelayDialog(blockSettingValue));
            wechatUnblockDelaySetting.setVisibility(View.VISIBLE);
            wechatUnblockDelayValue.setText(getWechatUnblockDelayText());
            wechatUnblockDelaySetting.setOnClickListener(
                    v -> showWechatUnblockDelayDialog(wechatUnblockDelayValue));
            Runnable refreshWechatUnblockDelayState = () -> {
                boolean available = !app.isGlobalBlock();
                wechatUnblockDelaySetting.setEnabled(available);
                wechatUnblockDelaySetting.setClickable(available);
                wechatUnblockDelaySetting.setFocusable(available);
                wechatUnblockDelaySetting.setAlpha(available ? 1f : 0.4f);
            };
            refreshWechatUnblockDelayState.run();
            onGlobalBlockChanged = refreshWechatUnblockDelayState;
            globalBlockHelp.setVisibility(View.GONE);
        } else {
            wechatUnblockDelaySetting.setVisibility(View.GONE);
            globalBlockHelp.setVisibility(View.VISIBLE);
            blockSettingValue.setText(app.getTargetWord());
            blockSetting.setOnClickListener(v ->
                    showTargetWordInputDialog(app, blockSettingValue));
        }
        floatingTextSourceValue.setText(
                appSettingsManager.getAppHintSource(app.getPackageName()));

        Runnable refreshIntervalState = () -> updateIntervalSettingValues(
                app,
                strictIntervalValue,
                relaxedIntervalValue,
                relaxedRemainingCount);
        refreshIntervalState.run();

        strictIntervalSetting.setOnClickListener(v -> {
            int[] intervals = RelaxManager.getStrictIntervals();
            showIntervalOptionsDialog(
                    "严格版",
                    intervalOptions(intervals),
                    indexOfInterval(intervals, relaxManager.getEffectiveAppInterval(app)),
                    which -> {
                        relaxManager.setAppInterval(app, intervals[which]);
                        FloatService.notifyIntervalChanged();
                        refreshIntervalState.run();
                    });
        });
        relaxedIntervalSetting.setOnClickListener(v -> showRelaxedModeDialog(
                app,
                refreshIntervalState));

        floatingTextSourceSetting.setOnClickListener(v ->
                showFloatingTextSourceDialog(app, () -> floatingTextSourceValue.setText(
                        appSettingsManager.getAppHintSource(app.getPackageName()))));
        floatingSizeSetting.setOnClickListener(v ->
                settingsDialogManager.showFloatingPositionDialogForApp(app));

        globalBlockToggle.setChecked(app.isGlobalBlock());
        bindGlobalBlockToggle(globalBlockToggle, app, onGlobalBlockChanged);
        String globalBlockHelpMessage = wechat
                ? ""
                : "全局屏蔽：该 APP 的所有页面都会被遮挡，也无法搜索";
        globalBlockHelp.setOnClickListener(v -> {
            android.app.AlertDialog.Builder helpBuilder = new android.app.AlertDialog.Builder(requireContext())
                    .setMessage(globalBlockHelpMessage)
                    .setPositiveButton("知道了", null);
            DialogHeaderHelper.createClosable(helpBuilder, "全局屏蔽说明").show();
        });

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(requireContext())
                .setView(dialogView);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosableCentered(builder, app.getAppName());
        if (deleteCustomAppSection != null && btnDeleteCustomApp != null) {
            boolean isCustom = customAppManager.isCustomApp(app.getPackageName());
            deleteCustomAppSection.setVisibility(isCustom ? View.VISIBLE : View.GONE);
            if (isCustom) {
                btnDeleteCustomApp.setOnClickListener(v -> {
                    dialog.dismiss();
                    showMathChallengeForDelete(app);
                });
            }
        }
        if (isAdded()) {
            Lifecycle lifecycle = getViewLifecycleOwner().getLifecycle();
            LifecycleEventObserver resumeRefreshObserver = (source, event) -> {
                if (event == Lifecycle.Event.ON_RESUME && dialog.isShowing()) {
                    refreshIntervalState.run();
                }
            };
            lifecycle.addObserver(resumeRefreshObserver);
            dialog.setOnDismissListener(d -> lifecycle.removeObserver(resumeRefreshObserver));
        }

        dialog.show();
    }

    private void updateIntervalSettingValues(
            CustomApp app,
            TextView strictIntervalValue,
            TextView relaxedIntervalValue,
            TextView relaxedRemainingCount) {
        int currentInterval = relaxManager.getAppInterval(app);
        // 实际生效间隔：宽松次数用完时回退到严格档最长时长，严格行应显示该回退值
        int effectiveInterval = relaxManager.getEffectiveAppInterval(app);
        boolean relaxedMode = relaxManager.isAppRelaxedMode(app);
        int remainingCount = relaxManager.getEffectiveRelaxedRemainingCount(app);
        // 宽松版但次数已用完：宽松不可用，实际回退到严格档，严格行显示回退时长
        boolean relaxedUsable = relaxedMode && remainingCount > 0;

        strictIntervalValue.setText(relaxedUsable
                ? "-"
                : RelaxManager.getIntervalDisplayText(effectiveInterval));
        relaxedIntervalValue.setText(relaxedUsable
                ? RelaxManager.getIntervalDisplayText(currentInterval)
                : "-");
        relaxedRemainingCount.setText("剩余 " + remainingCount + " 次");
    }

    private String getWechatBlockDelayText() {
        return formatWechatDelayText(
                appSettingsManager.isWechatBlockDelayEnabled(),
                appSettingsManager.getWechatBlockDelaySeconds());
    }

    private String getWechatUnblockDelayText() {
        return formatWechatDelayText(
                appSettingsManager.isWechatUnblockDelayEnabled(),
                appSettingsManager.getWechatUnblockDelaySeconds());
    }

    private String formatWechatDelayText(boolean enabled, int seconds) {
        return enabled
                ? getString(R.string.duration_seconds, seconds)
                : getString(R.string.wechat_block_delay_disabled);
    }

    /**
     * 微信「延迟屏蔽」设置弹窗：开关 + 3 个并排预设（20/30/60 秒）+ 自定义秒数输入（5-120 秒）。
     */
    private void showWechatBlockDelayDialog(TextView valueView) {
        showWechatDelayDialog(
                R.string.wechat_block_delay,
                R.string.wechat_block_delay_note,
                R.string.wechat_block_delay_enable,
                AppSettingsManager.getWechatBlockDelayOptions(),
                AppSettingsManager.WECHAT_BLOCK_DELAY_MIN_SECONDS,
                AppSettingsManager.WECHAT_BLOCK_DELAY_MAX_SECONDS,
                appSettingsManager.isWechatBlockDelayEnabled(),
                appSettingsManager.getWechatBlockDelaySeconds(),
                enabled -> {
                    appSettingsManager.setWechatBlockDelayEnabled(enabled);
                    valueView.setText(getWechatBlockDelayText());
                    FloatService.notifyWechatBlockDelayChanged();
                },
                delay -> {
                    appSettingsManager.setWechatBlockDelaySeconds(delay);
                    valueView.setText(getWechatBlockDelayText());
                    FloatService.notifyWechatBlockDelayChanged();
                });
    }

    /**
     * 微信「延迟解除屏蔽」设置弹窗：开关 + 3 个并排预设（5/10/20 秒）+ 自定义秒数输入（3-60 秒）。
     */
    private void showWechatUnblockDelayDialog(TextView valueView) {
        showWechatDelayDialog(
                R.string.wechat_unblock_delay,
                R.string.wechat_unblock_delay_note,
                R.string.wechat_unblock_delay_enable,
                AppSettingsManager.getWechatUnblockDelayOptions(),
                AppSettingsManager.WECHAT_UNBLOCK_DELAY_MIN_SECONDS,
                AppSettingsManager.WECHAT_UNBLOCK_DELAY_MAX_SECONDS,
                appSettingsManager.isWechatUnblockDelayEnabled(),
                appSettingsManager.getWechatUnblockDelaySeconds(),
                enabled -> {
                    appSettingsManager.setWechatUnblockDelayEnabled(enabled);
                    valueView.setText(getWechatUnblockDelayText());
                },
                delay -> {
                    appSettingsManager.setWechatUnblockDelaySeconds(delay);
                    valueView.setText(getWechatUnblockDelayText());
                });
    }

    private void showWechatDelayDialog(
            int titleRes,
            int noteRes,
            int enableLabelRes,
            int[] delays,
            int minCustomSeconds,
            int maxCustomSeconds,
            boolean initialEnabled,
            int checkedDelay,
            java.util.function.Consumer<Boolean> onToggleChanged,
            IntConsumer onDelaySelected) {
        settingsDialogManager.showDelaySecondsDialog(
                titleRes,
                noteRes,
                enableLabelRes,
                delays,
                minCustomSeconds,
                maxCustomSeconds,
                initialEnabled,
                checkedDelay,
                onToggleChanged,
                onDelaySelected);
    }

    private void showIntervalOptionsDialog(
            String title,
            String[] options,
            int checkedItem,
            IntConsumer onSelected) {
        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(requireContext())
                .setSingleChoiceItems(options, checkedItem, (dialog, which) -> {
                    onSelected.accept(which);
                    dialog.dismiss();
                });
        DialogHeaderHelper.createClosable(builder, title).show();
    }

    /**
     * 宽松版设置弹窗：左列选时长、右列选宽松次数，一次保存。
     * 宽松次数已用完时禁用时长列（今日无法再进入宽松），但仍可调整次数。
     */
    private void showRelaxedModeDialog(CustomApp app, Runnable onSelectionChanged) {
        int limitCount = alignRelaxedLimitCount(app, onSelectionChanged);
        int[] intervals = RelaxManager.getRelaxedIntervals();
        int currentInterval = relaxManager.getAppInterval(app);
        int remainingCount = relaxManager.getEffectiveRelaxedRemainingCount(app);

        LinearLayout container = new LinearLayout(requireContext());
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(24);
        container.setPadding(pad, dp(12), pad, dp(20));

        if (relaxManager.isShortScheduleClampedToday()) {
            TextView clampHint = new TextView(requireContext());
            clampHint.setText("今日防沉迷时长 ≤ 8 小时，宽松次数临时上限 1 次（单次时长沿用原配置）");
            clampHint.setTextSize(12);
            clampHint.setTextColor(0xFF757575);
            clampHint.setPadding(0, 0, 0, dp(10));
            container.addView(clampHint);
        }

        LinearLayout root = new LinearLayout(requireContext());
        root.setOrientation(LinearLayout.HORIZONTAL);
        container.addView(root);

        RadioGroup durationGroup = buildRelaxedOptionColumn(
                root,
                "时长",
                intervalOptions(intervals),
                indexOfInterval(intervals, currentInterval),
                remainingCount > 0);
        String[] countOptions = relaxedCountOptions();
        RadioGroup countGroup = buildRelaxedOptionColumn(
                root,
                "宽松次数",
                countOptions,
                limitCount - 1,
                true);

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(requireContext())
                .setView(container);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(builder, "宽松版");

        // 即时保存：选中时长/次数即生效，点击弹窗外空白处即可关闭
        countGroup.setOnCheckedChangeListener((group, checkedId) -> {
            if (checkedId >= 0 && checkedId < countOptions.length) {
                app.setRelaxedLimitCount(checkedId + 1);
                customAppManager.persistAppChange(app);
                onSelectionChanged.run();
                updateAppCardsDisplay();
            }
        });
        durationGroup.setOnCheckedChangeListener((group, checkedId) -> {
            if (checkedId >= 0 && checkedId < intervals.length) {
                relaxManager.setAppInterval(app, intervals[checkedId]);
                FloatService.notifyIntervalChanged();
                onSelectionChanged.run();
                updateAppCardsDisplay();
            }
        });

        dialog.show();
    }

    /**
     * 取该 APP 的宽松次数，超出当前上限时就地降到上限并落库。
     * 旧版本备份里可能存着更大的次数，不修正会「弹窗显示 2 次、实际按更大次数放行」。
     * @return 已对齐上限的宽松次数
     */
    private int alignRelaxedLimitCount(CustomApp app, Runnable onSelectionChanged) {
        int limitCount = app.getRelaxedLimitCount();
        int aligned = CustomApp.clampRelaxedLimitCount(limitCount);
        if (aligned != limitCount) {
            app.setRelaxedLimitCount(aligned);
            customAppManager.persistAppChange(app);
            onSelectionChanged.run();
            updateAppCardsDisplay();
        }
        return aligned;
    }

    /** 宽松次数的可选项文案：1 次 ~ 上限次。 */
    private String[] relaxedCountOptions() {
        String[] options = new String[CustomApp.MAX_RELAXED_LIMIT_COUNT];
        for (int i = 0; i < options.length; i++) {
            options[i] = (i + 1) + " 次";
        }
        return options;
    }

    /**
     * 构造宽松弹窗的一列单选组：标题 + RadioGroup，加入横向 root 中。
     */
    private RadioGroup buildRelaxedOptionColumn(
            LinearLayout root,
            String title,
            String[] options,
            int checkedIndex,
            boolean enabled) {
        LinearLayout column = new LinearLayout(requireContext());
        column.setOrientation(LinearLayout.VERTICAL);
        column.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView titleView = new TextView(requireContext());
        titleView.setText(title);
        titleView.setTextSize(15);
        titleView.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary));
        titleView.setTypeface(titleView.getTypeface(), android.graphics.Typeface.BOLD);
        titleView.setPadding(0, 0, 0, dp(8));
        column.addView(titleView);

        RadioGroup group = new RadioGroup(requireContext());
        group.setOrientation(RadioGroup.VERTICAL);
        for (int i = 0; i < options.length; i++) {
            RadioButton rb = new RadioButton(requireContext());
            rb.setText(options[i]);
            rb.setTextSize(15);
            rb.setId(i);
            rb.setEnabled(enabled);
            group.addView(rb);
        }
        if (checkedIndex >= 0 && checkedIndex < options.length) {
            group.check(checkedIndex);
        }
        group.setEnabled(enabled);
        column.addView(group);
        root.addView(column);
        return group;
    }

    private String[] intervalOptions(int[] intervals) {
        String[] options = new String[intervals.length];
        for (int i = 0; i < intervals.length; i++) {
            options[i] = RelaxManager.getIntervalDisplayText(intervals[i]);
        }
        return options;
    }

    private int indexOfInterval(int[] intervals, int interval) {
        for (int i = 0; i < intervals.length; i++) {
            if (intervals[i] == interval) {
                return i;
            }
        }
        return -1;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    private void showTargetWordInputDialog(CustomApp app, TextView targetWordValue) {
        EditText input = new EditText(requireContext());
        input.setHint("若多个关键词需空格分隔");
        input.setSingleLine(true);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(50)});
        input.setText(app.getTargetWord());
        input.setSelection(input.length());

        // 链接样式（蓝色 + 下划线）提示可点击；上下留白撑大触摸区域
        TextView inaccurateLink = new TextView(requireContext());
        inaccurateLink.setText("效果不准确点这");
        inaccurateLink.setTextSize(16);
        inaccurateLink.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_link));
        inaccurateLink.setPaintFlags(inaccurateLink.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        inaccurateLink.setPadding(0, dp(12), dp(12), dp(12));
        inaccurateLink.setOnClickListener(v -> showLooseMatchDialog(app));

        LinearLayout content = new LinearLayout(requireContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(8), dp(24), 0);
        content.addView(input);
        content.addView(inaccurateLink, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(requireContext())
                .setView(content)
                .setPositiveButton("确定", null)
                .setNegativeButton("取消", null);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(builder, "页面屏蔽关键词");
        dialog.setOnShowListener(ignored ->
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                    input.setError(null);
                    String targetWord = input.getText().toString().trim();
                    if (targetWord.isEmpty()) {
                        showInputError(input, "请输入关键词");
                        return;
                    }
                    app.setTargetWord(targetWord);
                    customAppManager.persistAppChange(app);
                    targetWordValue.setText(targetWord);
                    updateAppCardsDisplay();
                    dialog.dismiss();
                }));
        dialog.show();
    }

    /**
     * 「效果不准确」说明弹窗：勾选「宽松匹配」后页面关键词只匹配可见节点，勾选即时保存。
     */
    private void showLooseMatchDialog(CustomApp app) {
        TextView message = new TextView(requireContext());
        message.setText("如果很多不含关键词页面也被屏蔽，可勾选启用下方按钮");
        message.setTextSize(15);
        message.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary));

        CheckBox looseMatch = new CheckBox(requireContext());
        looseMatch.setText("宽松匹配");
        looseMatch.setTextSize(15);
        looseMatch.setChecked(app.isLooseMatch());
        looseMatch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            app.setLooseMatch(isChecked);
            customAppManager.persistAppChange(app);
        });

        LinearLayout content = new LinearLayout(requireContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(16), dp(24), dp(20));
        content.addView(message);
        LinearLayout.LayoutParams checkParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        checkParams.topMargin = dp(12);
        content.addView(looseMatch, checkParams);

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(requireContext())
                .setView(content);
        DialogHeaderHelper.createClosable(builder, "宽松匹配").show();
    }

    /**
     * 显示悬浮窗警示语来源选择对话框（单选列表风格）
     */
    private void showFloatingTextSourceDialog(CustomApp app, Runnable onSourceChanged) {
        String packageName = getPackageName(app);
        HintSourceDialog.show(
                requireContext(),
                "选择悬浮窗警示语来源",
                appSettingsManager.getAppHintSource(packageName),
                appSettingsManager.getAppHintCustomText(packageName),
                () -> showCustomTextInputDialog(app, onSourceChanged),
                () -> {
                    recordFloatingTextSource(Const.DEFAULT_HINT_SOURCE, app);
                    new TextFetcher(requireContext()).prefetchLatestText();
                    onSourceChanged.run();
                    UiFeedback.show(requireContext(), "已选择大模型作为悬浮窗警示语来源");
                });
    }

    /**
     * 显示自定义文字输入对话框
     */
    private void showCustomTextInputDialog(CustomApp app, Runnable onSourceChanged) {
        EditText input = new EditText(requireContext());
        input.setHint("请输入自定义警示语（不超过100字）");
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(100)});
        String currentCustomText = appSettingsManager.getAppHintCustomText(getPackageName(app));
        if (!currentCustomText.isEmpty()) {
            input.setText(currentCustomText);
            input.setSelection(input.length());
        }

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(requireContext())
                .setView(input)
                .setPositiveButton("确定", null)
                .setNegativeButton("取消", null);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(builder, "输入自定义警示语");
        dialog.setOnShowListener(ignored ->
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                input.setError(null);
                String customText = input.getText().toString().trim();
                if (!customText.isEmpty()) {
                    recordFloatingTextSource(Const.CUSTOM_HINT_SOURCE, customText, app);
                    onSourceChanged.run();
                    dialog.dismiss();
                    UiFeedback.show(requireContext(), "自定义警示语设置成功");
                } else {
                    showInputError(input, "请输入内容");
                }
            }));
        dialog.show();
    }

    private void bindGlobalBlockToggle(
            ToggleButton globalBlockToggle,
            CustomApp app,
            @Nullable Runnable onGlobalBlockChanged) {
        globalBlockToggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                setGlobalBlock(app, true);
                if (onGlobalBlockChanged != null) {
                    onGlobalBlockChanged.run();
                }
                return;
            }
            showMathChallengeForGlobalBlockToggle(globalBlockToggle, app, onGlobalBlockChanged);
        });
    }

    private void showMathChallengeForGlobalBlockToggle(
            ToggleButton globalBlockToggle,
            CustomApp app,
            @Nullable Runnable onGlobalBlockChanged) {
        View dialogView = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_math_challenge, null);
        TextView headerText = dialogView.findViewById(R.id.tv_math_header);
        TextView questionText = dialogView.findViewById(R.id.tv_math_question);
        EditText answerEdit = dialogView.findViewById(R.id.et_math_answer);
        TextView resultText = dialogView.findViewById(R.id.tv_math_result);
        Button submitButton = dialogView.findViewById(R.id.btn_submit_answer);
        Button cancelButton = dialogView.findViewById(R.id.btn_cancel_close);

        String settingLabel = getBlockSettingLabel(app);
        headerText.setText("🔢 回答算术题才能关闭" + settingLabel);
        String question = createDefaultMathQuestion();
        final int[] correctAnswer = {ArithmeticUtils.getMathAnswer(question)};
        questionText.setText(question);

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(requireContext())
                .setView(dialogView);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(builder, "关闭" + settingLabel + "验证");
        final boolean[] answerVerified = {false};
        dialog.setOnCancelListener(ignored -> {
            if (!answerVerified[0]) {
                restoreGlobalBlockToggle(globalBlockToggle, app, onGlobalBlockChanged);
            }
        });

        submitButton.setOnClickListener(v -> {
            String userAnswer = answerEdit.getText().toString().trim();
            if (userAnswer.isEmpty()) {
                UiFeedback.showTemporaryText(resultText, "⚠️ 请输入答案",
                        ContextCompat.getColor(requireContext(), R.color.status_warning));
                return;
            }

            try {
                if (Integer.parseInt(userAnswer) == correctAnswer[0]) {
                    answerVerified[0] = true;
                    submitButton.setEnabled(false);
                    DialogHeaderHelper.setCloseButtonEnabled(dialog, false);
                    UiFeedback.showTemporaryText(
                            resultText,
                            "✅ 答案正确！",
                            requireContext().getColor(android.R.color.holo_green_light));
                    new Handler(Looper.getMainLooper()).postDelayed(() -> {
                        dialog.dismiss();
                        setGlobalBlock(app, false);
                        if (onGlobalBlockChanged != null) {
                            onGlobalBlockChanged.run();
                        }
                    }, Const.TRANSIENT_FEEDBACK_DURATION_MS);
                    return;
                }

                UiFeedback.showTemporaryText(
                        resultText,
                        "❌ 答案错误，切到下一题",
                        requireContext().getColor(android.R.color.holo_red_light));
                answerEdit.setText("");
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    String newQuestion = createDefaultMathQuestion();
                    correctAnswer[0] = ArithmeticUtils.getMathAnswer(newQuestion);
                    questionText.setText(newQuestion);
                    resultText.setVisibility(View.GONE);
                }, Const.TRANSIENT_FEEDBACK_DURATION_MS);
            } catch (NumberFormatException e) {
                UiFeedback.showTemporaryText(resultText, "⚠️ 请输入有效数字",
                        ContextCompat.getColor(requireContext(), R.color.status_warning));
            }
        });

        cancelButton.setOnClickListener(v -> dialog.cancel());
        answerEdit.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER)) {
                submitButton.performClick();
                return true;
            }
            return false;
        });

        dialog.show();
        answerEdit.requestFocus();
    }

    private String createDefaultMathQuestion() {
        return ArithmeticUtils.customArithmetic(
                QuestionConst.ADD_LEN_DEFAULT,
                QuestionConst.SUB_LEN_DEFAULT,
                QuestionConst.MUL_FIRST_LEN_DEFAULT,
                QuestionConst.MUL_SECOND_LEN_DEFAULT);
    }

    private void restoreGlobalBlockToggle(
            ToggleButton globalBlockToggle,
            CustomApp app,
            @Nullable Runnable onGlobalBlockChanged) {
        globalBlockToggle.setOnCheckedChangeListener(null);
        globalBlockToggle.setChecked(true);
        bindGlobalBlockToggle(globalBlockToggle, app, onGlobalBlockChanged);
    }

    private void setGlobalBlock(CustomApp app, boolean enabled) {
        app.setGlobalBlock(enabled);
        customAppManager.persistAppChange(app);
        String settingLabel = getBlockSettingLabel(app);
        UiFeedback.show(requireContext(), (enabled ? "已开启" : "已关闭") + settingLabel);
    }

    /**
     * 记录悬浮窗警示语来源
     */
    private void recordFloatingTextSource(String source, String customText, CustomApp app) {
        // 获取当前选中的APP包名
        String currentAppPackage = getPackageName(app);
        if (currentAppPackage == null) {
            android.util.Log.e("HomeFragment", "无法获取当前选中的APP包名");
            return;
        }
        
        // 使用SettingsManager存储，为每个APP独立存储
        appSettingsManager.setAppHintSource(currentAppPackage, source);
        if (customText != null && !customText.isEmpty()) {
            appSettingsManager.setAppHintCustomText(currentAppPackage, customText);
        }
        FloatService.notifyHintSourceChanged();
        android.util.Log.d("HomeFragment", "APP " + currentAppPackage + " 悬浮窗警示语来源已保存: " + source + ", 自定义文字: " + customText);
    }
    
    /**
     * 记录悬浮窗警示语来源（重载方法，用于只有source参数的情况）
     */
    private void recordFloatingTextSource(String source, CustomApp app) {
        recordFloatingTextSource(source, null, app);
    }

    /**
     * 获取当前选中的APP包名
     */
    private String getCurrentSelectedAppPackage() {
        // 这里需要根据你的实际逻辑获取当前选中的APP包名
        // 可能需要从全局变量、SharedPreferences或其他地方获取
        // 暂时返回null，需要你补充具体的获取逻辑
        return null;
    }

    /**
     * 显示"删除前验证"算术题弹窗，仅用于删除手动添加的自定义APP
     */
    private void showMathChallengeForDelete(CustomApp app) {
        final String packageName = app.getPackageName();

        View dialogView = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_math_challenge, null);

        TextView headerText = dialogView.findViewById(R.id.tv_math_header);
        TextView questionText = dialogView.findViewById(R.id.tv_math_question);
        EditText answerEdit = dialogView.findViewById(R.id.et_math_answer);
        TextView resultText = dialogView.findViewById(R.id.tv_math_result);
        Button submitButton = dialogView.findViewById(R.id.btn_submit_answer);
        Button cancelButton = dialogView.findViewById(R.id.btn_cancel_close);

        if (headerText != null) {
            headerText.setText("🔢 回答算术题才能删除APP");
        }

        String question = ArithmeticUtils.customArithmetic(QuestionConst.ADD_LEN_CARD, QuestionConst.SUB_LEN_CARD, QuestionConst.MUL_FIRST_CARD, QuestionConst.MUL_SECOND_CARD);
        final int[] correctAnswer = {ArithmeticUtils.getMathAnswer(question)};
        questionText.setText(question);

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(requireContext())
                .setView(dialogView);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(builder, "删除前验证");

        submitButton.setOnClickListener(v -> {
            String userAnswer = answerEdit.getText().toString().trim();
            if (userAnswer.isEmpty()) {
                UiFeedback.showTemporaryText(resultText, "⚠️ 请输入答案",
                        ContextCompat.getColor(requireContext(), R.color.status_warning));
                return;
            }

            try {
                int answer = Integer.parseInt(userAnswer);
                if (answer == correctAnswer[0]) {
                    submitButton.setEnabled(false);
                    DialogHeaderHelper.setCloseButtonEnabled(dialog, false);
                    UiFeedback.showTemporaryText(
                            resultText,
                            "✅ 答案正确！",
                            requireContext().getColor(android.R.color.holo_green_light));

                    new Handler(Looper.getMainLooper()).postDelayed(() -> {
                        if (dialog.isShowing()) {
                            dialog.dismiss();
                        }
                        // 删除APP并立即清理每-APP设置；先快照以便撤销时恢复
                        List<String> orderBeforeDelete =
                                customAppManager.getCurrentAppOrderPackages();
                        AppSettingsSnapshot snapshot = new AppSettingsSnapshot();
                        appSettingsManager.captureInto(snapshot, packageName);
                        relaxManager.captureInto(snapshot, packageName);
                        boolean removed = customAppManager.removeCustomApp(packageName);
                        if (removed) {
                            android.util.Log.d(TAG, "已删除自定义APP: " + packageName);
                            appSettingsManager.clearAppSettings(packageName);
                            relaxManager.clearAppSettings(packageName);
                            if (!isAdded() || getView() == null) {
                                return;
                            }
                            updateAppCardsDisplay();
                            showDeleteUndo(app, snapshot, orderBeforeDelete);
                        } else if (isAdded() && getView() != null) {
                            UiFeedback.showError(requireContext(), "删除失败");
                        }
                    }, Const.TRANSIENT_FEEDBACK_DURATION_MS);

                } else {
                    UiFeedback.showTemporaryText(
                            resultText,
                            "❌ 答案错误，切到下一题",
                            requireContext().getColor(android.R.color.holo_red_light));

                    answerEdit.setText("");

                    new Handler(Looper.getMainLooper()).postDelayed(() -> {
                        if (!isAdded() || !dialog.isShowing()) {
                            return;
                        }
                        String newQuestion = ArithmeticUtils.customArithmetic(
                                QuestionConst.ADD_LEN_MAX, QuestionConst.ADD_LEN_MAX, QuestionConst.MUL_LEN_MAX, QuestionConst.MUL_LEN_MAX);
                        correctAnswer[0] = ArithmeticUtils.getMathAnswer(newQuestion);
                        questionText.setText(newQuestion);
                        answerEdit.setText("");
                        resultText.setVisibility(View.GONE);
                    }, Const.TRANSIENT_FEEDBACK_DURATION_MS);
                }
            } catch (NumberFormatException e) {
                UiFeedback.showTemporaryText(resultText, "⚠️ 请输入有效数字",
                        ContextCompat.getColor(requireContext(), R.color.status_warning));
            }
        });

        cancelButton.setOnClickListener(v -> dialog.dismiss());

        answerEdit.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE ||
                (event != null && event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER)) {
                submitButton.performClick();
                return true;
            }
            return false;
        });

        dialog.show();

        answerEdit.requestFocus();
    }

    /**
     * 显示算术题验证弹窗用于关闭屏蔽
     */
    private void showMathChallengeForMonitorToggle(CustomApp app, String packageName) {
        if (isWechat(app) && !app.isGlobalBlock()) {
            relaxManager.setAppMonitoringEnabled(packageName, false);
            if (appCardAdapter != null) {
                appCardAdapter.notifyAppChanged(packageName);
            }
            refreshPermissionStatus();
            return;
        }

        // 创建算术题验证弹窗
        View dialogView = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_math_challenge, null);
        
        TextView questionText = dialogView.findViewById(R.id.tv_math_question);
        EditText answerEdit = dialogView.findViewById(R.id.et_math_answer);
        TextView resultText = dialogView.findViewById(R.id.tv_math_result);
        Button submitButton = dialogView.findViewById(R.id.btn_submit_answer);
        Button cancelButton = dialogView.findViewById(R.id.btn_cancel_close);
        
        // 生成算术题
        String question = ArithmeticUtils.customArithmetic(QuestionConst.ADD_LEN_CARD, QuestionConst.SUB_LEN_CARD, QuestionConst.MUL_FIRST_CARD, QuestionConst.MUL_SECOND_CARD);
        final int[] correctAnswer = {ArithmeticUtils.getMathAnswer(question)};
        questionText.setText(question);
        
        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(requireContext())
                .setView(dialogView);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(builder, "关闭屏蔽验证");
        dialog.setOnCancelListener(ignored -> {
            if (appCardAdapter != null) {
                appCardAdapter.notifyAppChanged(packageName);
            }
            refreshPermissionStatus();
        });

        // 提交答案按钮
        submitButton.setOnClickListener(v -> {
            String userAnswer = answerEdit.getText().toString().trim();
            if (userAnswer.isEmpty()) {
                UiFeedback.showTemporaryText(resultText, "⚠️ 请输入答案",
                        ContextCompat.getColor(requireContext(), R.color.status_warning));
                return;
            }
            
            try {
                int answer = Integer.parseInt(userAnswer);
                if (answer == correctAnswer[0]) {
                    // 答案正确，关闭屏蔽
                    submitButton.setEnabled(false);
                    DialogHeaderHelper.setCloseButtonEnabled(dialog, false);
                    UiFeedback.showTemporaryText(
                            resultText,
                            "✅ 答案正确！",
                            requireContext().getColor(android.R.color.holo_green_light));
                    
                    // 延迟关闭弹窗并执行关闭屏蔽
                    new Handler().postDelayed(() -> {
                        dialog.dismiss();
                        relaxManager.setAppMonitoringEnabled(packageName, false);
                        android.util.Log.d("HomeFragment", "算术题验证通过，关闭屏蔽: " + packageName);
                        UiFeedback.show(requireContext(), "已关闭屏蔽");
                        
                        // 更新APP列表显示
                        if (appCardAdapter != null) {
                            appCardAdapter.notifyAppChanged(packageName);
                        }
                        refreshPermissionStatus();
                    }, Const.TRANSIENT_FEEDBACK_DURATION_MS);
                    
                } else {
                    // 答案错误
                    UiFeedback.showTemporaryText(
                            resultText,
                            "❌ 答案错误，切到下一题",
                            requireContext().getColor(android.R.color.holo_red_light));
                    
                    // 清空输入框
                    answerEdit.setText("");
                    
                    // 3秒后生成新题目
                    new Handler().postDelayed(() -> {
                        String newQuestion = ArithmeticUtils.customArithmetic(
                                QuestionConst.ADD_LEN_MAX, QuestionConst.ADD_LEN_MAX, QuestionConst.MUL_LEN_MAX, QuestionConst.MUL_LEN_MAX);
                        correctAnswer[0] = ArithmeticUtils.getMathAnswer(newQuestion);
                        questionText.setText(newQuestion);
                        answerEdit.setText("");
                        resultText.setVisibility(View.GONE);
                    }, Const.TRANSIENT_FEEDBACK_DURATION_MS);
                }
            } catch (NumberFormatException e) {
                UiFeedback.showTemporaryText(resultText, "⚠️ 请输入有效数字",
                        ContextCompat.getColor(requireContext(), R.color.status_warning));
            }
        });
        
        // 取消关闭屏蔽，恢复开关状态
        cancelButton.setOnClickListener(v -> dialog.cancel());
        
        // 回车键提交答案
        answerEdit.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE || 
                (event != null && event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER)) {
                submitButton.performClick();
                return true;
            }
            return false;
        });
        
        dialog.show();
        
        // 让输入框获得焦点
        answerEdit.requestFocus();
    }

    private void showDeleteUndo(
            CustomApp deletedApp,
            AppSettingsSnapshot snapshot,
            List<String> orderBeforeDelete) {
        Snackbar snackbar = UiFeedback.make(requireView(), "已删除")
                .setAction("撤销", v -> {
                    boolean restored = customAppManager.addCustomApp(
                            deletedApp.getAppName(),
                            deletedApp.getPackageName(),
                            deletedApp.getTargetWord(),
                            deletedApp.getRelaxedLimitCount(),
                            deletedApp.isGlobalBlock(),
                            deletedApp.getLooseMatchSetting());
                    if (restored) {
                        // 每-APP设置与当日状态已在删除时清理，此处从快照一并恢复
                        appSettingsManager.restoreFrom(snapshot, deletedApp.getPackageName());
                        relaxManager.restoreFrom(snapshot, deletedApp.getPackageName());
                        customAppManager.updateAppOrder(orderBeforeDelete);
                        FloatService.notifyIntervalChanged();
                        FloatService.notifyHintSourceChanged();
                        if (isAdded()) {
                            updateAppCardsDisplay();
                        }
                    }
                });
        snackbar.show();
    }

    private void showInputError(
            TextInputLayout layout,
            TextInputEditText input,
            String message) {
        UiFeedback.showInputError(layout, input, message);
    }

    private void showInputError(EditText input, String message) {
        UiFeedback.showInputError(input, message);
    }

    @Override
    public void onResume() {
        super.onResume();
        // 更新APP列表
        updateAppList();
        // 更新APP卡片数据并刷新图标缓存以感知应用安装/卸载变化
        if (appCardAdapter != null) {
            appCardAdapter.clearIconCache();
            appCardAdapter.updateData(allApps);
        }
        refreshPermissionStatus();
        
        // 启动倒计时
        startCountdown();
    }
    
    @Override
    public void onPause() {
        super.onPause();
        // 停止倒计时
        stopCountdown();
    }
    
    @Override
    public void onDestroy() {
        super.onDestroy();
        // 清理资源
        stopCountdown();
        countdownHandler = null;
        countdownRunnable = null;
    }

    @Override
    public void onDestroyView() {
        stopCountdown();
        dismissAppPickerLoadingDialog();
        if (itemTouchHelper != null) {
            itemTouchHelper.attachToRecyclerView(null);
            itemTouchHelper = null;
        }
        isDraggingCard = false;
        rvAppCards = null;
        appCardAdapter = null;
        statusHeaderView = null;
        statusDotView = null;
        statusTitleView = null;
        statusSummaryView = null;
        statusChevronView = null;
        statusDetailsView = null;
        rowStatusSchedule = null;
        tvStatusScheduleValue = null;
        rowPermOverlay = null;
        tvPermOverlayState = null;
        rowPermAccessibility = null;
        tvPermAccessibilityState = null;
        rowPermBackground = null;
        tvPermBackgroundState = null;
        rowPermAutoStart = null;
        tvPermAutoStartState = null;
        rowPermBatteryOpt = null;
        tvPermBatteryOptState = null;
        btnConfirmManualPermissions = null;
        lastRenderedAccessibilityDisconnected = null;
        lastRenderedLeisureSeconds = -1;
        lastRenderedScheduleSummary = null;
        super.onDestroyView();
    }

    /**
     * 供外部调用的方法，用于更新APP卡片显示
     */
    public void updateAppCardsDisplay() {
        updateAppList();
        if (appCardAdapter != null) {
            appCardAdapter.updateData(allApps);
        }
        refreshPermissionStatus();
    }
    
    /**
     * 启动倒计时
     */
    private void startCountdown() {
        if (countdownHandler == null) {
            countdownHandler = new Handler(Looper.getMainLooper());
        }

        if (countdownRunnable == null) {
            countdownRunnable = new Runnable() {
                @Override
                public void run() {
                    // 仅局部刷新有倒计时变化的卡片，避免整表重置取消点击事件；拖拽期间暂停刷新
                    if (!isDraggingCard && appCardAdapter != null) {
                        appCardAdapter.refreshCountdowns();
                    }
                    if (!isDraggingCard && isAdded() && statusTitleView != null) {
                        boolean accessibilityEnabled =
                                PermissionStatus.isAccessibilityServiceEnabled(requireContext());
                        boolean disconnected =
                                isAccessibilityServiceDisconnected(accessibilityEnabled);
                        long leisureRemainingMs = leisureTimeManager != null
                                ? leisureTimeManager.getMaxLeisureTimeRemainingMillis()
                                : 0L;
                        int leisureSeconds = leisureRemainingMs > 0L
                                ? (int) (leisureRemainingMs / 1000L)
                                : -1;
                        String scheduleSummary = scheduleManager != null
                                ? scheduleManager.formatHomeScheduleSummary(System.currentTimeMillis())
                                : "全天生效";
                        if (lastRenderedAccessibilityDisconnected == null
                                || lastRenderedAccessibilityDisconnected != disconnected
                                || lastRenderedLeisureSeconds != leisureSeconds
                                || !scheduleSummary.equals(lastRenderedScheduleSummary)) {
                            refreshPermissionStatus();
                        }
                    }
                    // 每秒更新一次
                    if (countdownHandler != null) {
                        countdownHandler.postDelayed(this, 1000);
                    }
                }
            };
        }

        countdownHandler.removeCallbacks(countdownRunnable);
        countdownHandler.postDelayed(countdownRunnable, 1000);
    }
    
    /**
     * 停止倒计时
     */
    private void stopCountdown() {
        if (countdownHandler != null && countdownRunnable != null) {
            countdownHandler.removeCallbacks(countdownRunnable);
        }
    }
} 
