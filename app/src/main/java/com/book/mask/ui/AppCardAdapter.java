package com.book.mask.ui;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.TouchDelegate;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.ToggleButton;

import androidx.annotation.NonNull;
import androidx.cardview.widget.CardView;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.book.mask.R;
import com.book.mask.config.CustomApp;
import com.book.mask.personalize.LeisureTimeManager;
import com.book.mask.personalize.RelaxManager;
import com.book.mask.util.DateUtils;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class AppCardAdapter extends RecyclerView.Adapter<AppCardAdapter.AppCardViewHolder> {

    private static final Object PAYLOAD_COUNTDOWN = new Object();
    private static final long STYLE_TRANSITION_DURATION_MS = 180L;
    private static final float DISABLED_ICON_ALPHA = 0.55f;
    private static final float DISABLED_ICON_SATURATION = 0.2f;

    private List<CustomApp> apps; // 包含预定义APP和自定义APP
    private final RelaxManager relaxManager;
    private LeisureTimeManager leisureTimeManager;
    private final Map<String, Integer> displayedRemainingSecondsByPkg = new HashMap<>();
    private final Map<String, Integer> displayedRelaxedCountByPkg = new HashMap<>();
    private final Map<String, Boolean> displayedEnabledByPkg = new HashMap<>();
    private final Map<String, Drawable> iconCache = new HashMap<>();
    private final Set<String> missingIconPackages = new HashSet<>();
    private final ColorMatrixColorFilter disabledIconFilter;
    private final ArgbEvaluator argbEvaluator = new ArgbEvaluator();
    private final OnAppCardClickListener listener;
    private final OnMonitorToggleListener monitorListener;

    public interface OnAppCardClickListener {
        void onAppCardClick(CustomApp app);
    }

    public interface OnMonitorToggleListener {
        void onMonitorToggle(CustomApp app, boolean isEnabled);
    }

    public AppCardAdapter(
            List<CustomApp> apps,
            RelaxManager relaxManager,
            OnAppCardClickListener listener,
            OnMonitorToggleListener monitorListener) {
        this.apps = apps;
        this.relaxManager = relaxManager;
        this.listener = listener;
        this.monitorListener = monitorListener;
        ColorMatrix matrix = new ColorMatrix();
        matrix.setSaturation(DISABLED_ICON_SATURATION);
        this.disabledIconFilter = new ColorMatrixColorFilter(matrix);
        setHasStableIds(true);
    }

    @Override
    public long getItemId(int position) {
        CustomApp app = apps.get(position);
        return app == null ? 0L : stablePackageId(app.getPackageName());
    }

    private static long stablePackageId(String packageName) {
        if (packageName == null) {
            return 0L;
        }
        long hash = 0xcbf29ce484222325L;
        for (int i = 0; i < packageName.length(); i++) {
            hash ^= packageName.charAt(i);
            hash *= 0x100000001b3L;
        }
        return hash & 0x3FFFFFFFFFFFFFFFL;
    }

    @NonNull
    @Override
    public AppCardViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_app_card, parent, false);
        return new AppCardViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull AppCardViewHolder holder, int position) {
        holder.bind(apps.get(position));
    }

    @Override
    public void onBindViewHolder(
            @NonNull AppCardViewHolder holder,
            int position,
            @NonNull List<Object> payloads) {
        if (!payloads.isEmpty()) {
            holder.bindStatusText(apps.get(position));
            return;
        }
        super.onBindViewHolder(holder, position, payloads);
    }

    @Override
    public void onViewRecycled(@NonNull AppCardViewHolder holder) {
        holder.cancelStyleAnimation();
        super.onViewRecycled(holder);
    }

    @Override
    public int getItemCount() {
        return apps == null ? 0 : apps.size();
    }

    public void updateData(List<CustomApp> newApps) {
        this.apps = newApps;
        displayedRemainingSecondsByPkg.clear();
        displayedRelaxedCountByPkg.clear();
        displayedEnabledByPkg.clear();
        notifyDataSetChanged();
    }

    public void clearIconCache() {
        iconCache.clear();
        missingIconPackages.clear();
    }

    public void notifyAppChanged(String packageName) {
        if (apps == null || packageName == null) {
            return;
        }
        for (int i = 0; i < apps.size(); i++) {
            CustomApp app = apps.get(i);
            if (app != null && packageName.equals(app.getPackageName())) {
                notifyItemChanged(i);
                return;
            }
        }
    }

    public List<CustomApp> getApps() {
        return apps;
    }

    public boolean moveItem(int fromPosition, int toPosition) {
        if (apps == null
                || fromPosition < 0 || fromPosition >= apps.size()
                || toPosition < 0 || toPosition >= apps.size()
                || fromPosition == toPosition) {
            return false;
        }
        if (fromPosition < toPosition) {
            for (int i = fromPosition; i < toPosition; i++) {
                Collections.swap(apps, i, i + 1);
            }
        } else {
            for (int i = fromPosition; i > toPosition; i--) {
                Collections.swap(apps, i, i - 1);
            }
        }
        notifyItemMoved(fromPosition, toPosition);
        return true;
    }

    public void refreshCountdowns() {
        if (apps == null || relaxManager == null) {
            return;
        }
        for (int i = 0; i < apps.size(); i++) {
            CustomApp app = apps.get(i);
            if (app == null) {
                continue;
            }
            String pkg = app.getPackageName();
            boolean isEnabled = relaxManager.shouldMonitorApp(pkg);
            boolean leisureActive = isAnyLeisureTimeActive();
            long remainingTime = isEnabled ? relaxManager.getAppRemainingTime(app) : -1;
            int currentSeconds = (isEnabled && remainingTime > 0 && !leisureActive)
                    ? (int) (remainingTime / 1000) : -1;
            int currentRelaxedCount = relaxManager.getEffectiveRelaxedRemainingCount(app);
            Boolean previousEnabled = displayedEnabledByPkg.get(pkg);
            Integer previousSeconds = displayedRemainingSecondsByPkg.get(pkg);
            Integer previousRelaxedCount = displayedRelaxedCountByPkg.get(pkg);
            if (previousEnabled == null || previousEnabled != isEnabled
                    || previousSeconds == null || previousSeconds != currentSeconds
                    || previousRelaxedCount == null || previousRelaxedCount != currentRelaxedCount) {
                notifyItemChanged(i, PAYLOAD_COUNTDOWN);
            }
        }
    }

    private boolean isAnyLeisureTimeActive() {
        return leisureTimeManager != null && leisureTimeManager.isAnyLeisureTimeActive();
    }

    private Drawable loadAppIcon(Context context, String packageName) {
        if (packageName == null || packageName.isEmpty()
                || missingIconPackages.contains(packageName)) {
            return ContextCompat.getDrawable(context, R.drawable.ic_app_placeholder);
        }
        Drawable cached = iconCache.get(packageName);
        if (cached != null) {
            return cached;
        }
        try {
            Drawable icon = context.getPackageManager().getApplicationIcon(packageName).mutate();
            iconCache.put(packageName, icon);
            return icon;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            missingIconPackages.add(packageName);
            return ContextCompat.getDrawable(context, R.drawable.ic_app_placeholder);
        }
    }

    class AppCardViewHolder extends RecyclerView.ViewHolder {
        private final CardView cardView;
        private final ImageView ivAppIcon;
        private final TextView tvAppName;
        private final TextView tvAppStatus;
        private final ToggleButton toggleMonitor;
        private CustomApp boundApp;
        private String lastBoundPackage;
        private Boolean lastBoundEnabled;
        private ValueAnimator styleAnimator;

        AppCardViewHolder(@NonNull View itemView) {
            super(itemView);
            cardView = itemView instanceof CardView ? (CardView) itemView : null;
            ivAppIcon = itemView.findViewById(R.id.iv_app_icon);
            tvAppName = itemView.findViewById(R.id.tv_app_name);
            tvAppStatus = itemView.findViewById(R.id.tv_app_status);
            toggleMonitor = itemView.findViewById(R.id.toggle_monitor);

            expandToggleTouchArea();

            // 卡片点击事件
            itemView.setOnClickListener(v -> {
                CustomApp app = resolveBoundApp();
                if (app != null && listener != null) {
                    listener.onAppCardClick(app);
                }
            });

            // 监测开关点击事件
            toggleMonitor.setOnClickListener(v -> {
                CustomApp app = resolveBoundApp();
                if (app != null && monitorListener != null) {
                    boolean isEnabled = toggleMonitor.isChecked();
                    monitorListener.onMonitorToggle(app, isEnabled);
                }
            });
        }

        private void expandToggleTouchArea() {
            if (toggleMonitor == null) {
                return;
            }
            View cardContent = itemView.findViewById(R.id.layout_card_content);
            View toggleRow = (View) toggleMonitor.getParent();
            if (cardContent == null || toggleRow == null) {
                return;
            }
            cardContent.addOnLayoutChangeListener((v, left, top, right, bottom,
                    oldLeft, oldTop, oldRight, oldBottom) -> {
                if (toggleMonitor.getWidth() <= 0 || toggleMonitor.getHeight() <= 0) {
                    return;
                }
                Rect rect = new Rect();
                toggleMonitor.getHitRect(rect);
                rect.offset(toggleRow.getLeft(), toggleRow.getTop());
                float density = itemView.getResources().getDisplayMetrics().density;
                rect.left -= Math.round(8 * density);
                rect.top -= Math.round(6 * density);
                rect.right += Math.round(12 * density);
                rect.bottom += Math.round(9 * density);
                cardContent.setTouchDelegate(new TouchDelegate(rect, toggleMonitor));
            });
        }

        private CustomApp resolveBoundApp() {
            int position = getAdapterPosition();
            if (position != RecyclerView.NO_POSITION && apps != null && position < apps.size()) {
                return apps.get(position);
            }
            return boundApp;
        }

        void cancelStyleAnimation() {
            if (styleAnimator != null) {
                styleAnimator.cancel();
                styleAnimator = null;
            }
            if (ivAppIcon != null) {
                ivAppIcon.animate().cancel();
            }
        }

        void bind(CustomApp app) {
            this.boundApp = app;
            if (app == null || relaxManager == null) {
                return;
            }

            String appName = app.getAppName();
            String packageName = app.getPackageName();

            if (tvAppName != null) {
                tvAppName.setText(appName);
            }
            if (ivAppIcon != null) {
                Drawable icon = loadAppIcon(itemView.getContext(), packageName);
                ivAppIcon.setImageDrawable(icon);
            }

            boolean isEnabled = relaxManager.shouldMonitorApp(packageName);
            boolean animateTransition = packageName != null
                    && packageName.equals(lastBoundPackage)
                    && lastBoundEnabled != null
                    && lastBoundEnabled != isEnabled;

            if (toggleMonitor != null) {
                toggleMonitor.setChecked(isEnabled);
            }
            applyCardStyle(isEnabled, animateTransition);

            lastBoundPackage = packageName;
            lastBoundEnabled = isEnabled;

            bindStatusText(app);
        }

        private void applyCardStyle(boolean isEnabled, boolean animate) {
            Context context = itemView.getContext();
            int targetBgColor = ContextCompat.getColor(
                    context, isEnabled ? R.color.bg_card : R.color.bg_card_disabled);
            int targetNameColor = ContextCompat.getColor(
                    context, isEnabled ? R.color.text_primary : R.color.text_secondary);
            float targetIconAlpha = isEnabled ? 1f : DISABLED_ICON_ALPHA;

            cancelStyleAnimation();

            if (tvAppName != null) {
                tvAppName.setTextColor(targetNameColor);
            }
            if (ivAppIcon != null) {
                ivAppIcon.setColorFilter(isEnabled ? null : disabledIconFilter);
            }

            if (animate && cardView != null) {
                int startBgColor = ContextCompat.getColor(
                        context, isEnabled ? R.color.bg_card_disabled : R.color.bg_card);
                styleAnimator = ValueAnimator.ofFloat(0f, 1f);
                styleAnimator.setDuration(STYLE_TRANSITION_DURATION_MS);
                styleAnimator.addUpdateListener(animator -> {
                    float fraction = (float) animator.getAnimatedValue();
                    int color = (int) argbEvaluator.evaluate(fraction, startBgColor, targetBgColor);
                    cardView.setCardBackgroundColor(color);
                });
                styleAnimator.start();
                if (ivAppIcon != null) {
                    ivAppIcon.animate()
                            .alpha(targetIconAlpha)
                            .setDuration(STYLE_TRANSITION_DURATION_MS)
                            .start();
                }
            } else {
                if (cardView != null) {
                    cardView.setCardBackgroundColor(targetBgColor);
                }
                if (ivAppIcon != null) {
                    ivAppIcon.setAlpha(targetIconAlpha);
                }
            }
        }

        void bindStatusText(CustomApp app) {
            this.boundApp = app;
            if (app == null || relaxManager == null || tvAppStatus == null) {
                return;
            }

            String pkg = app.getPackageName();
            boolean isEnabled = relaxManager.shouldMonitorApp(pkg);
            if (leisureTimeManager == null) {
                leisureTimeManager = new LeisureTimeManager(itemView.getContext());
            }
            boolean leisureActive = leisureTimeManager.isAnyLeisureTimeActive();
            long remainingTime = isEnabled ? relaxManager.getAppRemainingTime(app) : -1;
            int remainingCount = relaxManager.getEffectiveRelaxedRemainingCount(app);
            int currentSeconds = (isEnabled && remainingTime > 0 && !leisureActive)
                    ? (int) (remainingTime / 1000) : -1;

            displayedEnabledByPkg.put(pkg, isEnabled);
            displayedRemainingSecondsByPkg.put(pkg, currentSeconds);
            displayedRelaxedCountByPkg.put(pkg, remainingCount);

            if (!isEnabled) {
                tvAppStatus.setText("未开启");
                tvAppStatus.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
                tvAppStatus.setTextColor(
                        ContextCompat.getColor(itemView.getContext(), R.color.text_tertiary));
            } else if (remainingTime > 0 && !leisureActive) {
                tvAppStatus.setText("解禁 " + DateUtils.formatRemainingTime(remainingTime));
                tvAppStatus.setGravity(Gravity.CENTER);
                tvAppStatus.setTextColor(
                        ContextCompat.getColor(itemView.getContext(), R.color.accent_countdown));
            } else {
                tvAppStatus.setText("宽松剩余 " + remainingCount + " 次");
                tvAppStatus.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
                tvAppStatus.setTextColor(
                        ContextCompat.getColor(itemView.getContext(), R.color.text_secondary));
            }
        }
    }
}
