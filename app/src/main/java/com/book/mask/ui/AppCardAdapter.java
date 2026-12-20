package com.book.mask.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.ToggleButton;

import androidx.annotation.NonNull;
import androidx.cardview.widget.CardView;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.book.mask.R;
import com.book.mask.personalize.LeisureTimeManager;
import com.book.mask.personalize.RelaxManager;
import com.book.mask.config.CustomApp;
import com.book.mask.config.CustomAppManager;
import com.book.mask.util.DateUtils;

import java.util.List;

public class AppCardAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private static final int VIEW_TYPE_APP = 0;
    private static final int VIEW_TYPE_ADD = 1;
    private static final Object PAYLOAD_COUNTDOWN = new Object();
    private static final long ADD_CARD_ITEM_ID = Long.MAX_VALUE;

    private List<CustomApp> apps; // 包含预定义APP和自定义APP
    private RelaxManager relaxManager;
    private LeisureTimeManager leisureTimeManager;
    private final java.util.Map<String, Integer> displayedRemainingSecondsByPkg =
            new java.util.HashMap<>();
    private final java.util.Map<String, Integer> displayedRelaxedCountByPkg =
            new java.util.HashMap<>();
    private OnAppCardClickListener listener;
    private OnMonitorToggleListener monitorListener;
    private OnEditClickListener editListener;
    private OnDeleteClickListener deleteListener;
    private OnAddClickListener addListener;

    public interface OnAppCardClickListener {
        void onAppCardClick(CustomApp app);
    }

    public interface OnMonitorToggleListener {
        void onMonitorToggle(CustomApp app, boolean isEnabled);
    }

    public interface OnEditClickListener {
        void onEditClick(CustomApp app);
    }

    public interface OnDeleteClickListener {
        void onDeleteClick(CustomApp app);
    }

    public interface OnAddClickListener {
        void onAddClick();
    }

    public AppCardAdapter(List<CustomApp> apps, RelaxManager relaxManager,
                         OnAppCardClickListener listener, OnMonitorToggleListener monitorListener,
                         OnEditClickListener editListener, OnDeleteClickListener deleteListener,
                         OnAddClickListener addListener) {
        this.apps = apps;
        this.relaxManager = relaxManager;
        this.listener = listener;
        this.monitorListener = monitorListener;
        this.editListener = editListener;
        this.deleteListener = deleteListener;
        this.addListener = addListener;
        setHasStableIds(true);
    }

    @Override
    public long getItemId(int position) {
        if (isAddCardPosition(position)) {
            return ADD_CARD_ITEM_ID;
        }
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
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        int layoutId = viewType == VIEW_TYPE_ADD ? R.layout.item_add_app_card : R.layout.item_app_card;
        View view = LayoutInflater.from(parent.getContext()).inflate(layoutId, parent, false);
        return viewType == VIEW_TYPE_ADD ? new AddAppViewHolder(view) : new AppCardViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        if (holder instanceof AppCardViewHolder) {
            ((AppCardViewHolder) holder).bind(apps.get(position));
        } else if (holder instanceof AddAppViewHolder) {
            ((AddAppViewHolder) holder).bind(apps.size() % 2 == 0);
        }
    }

    @Override
    public void onBindViewHolder(
            @NonNull RecyclerView.ViewHolder holder,
            int position,
            @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && holder instanceof AppCardViewHolder) {
            ((AppCardViewHolder) holder).bindStatusText(apps.get(position));
            return;
        }
        super.onBindViewHolder(holder, position, payloads);
    }

    @Override
    public int getItemCount() {
        return apps.size() + 1;
    }

    @Override
    public int getItemViewType(int position) {
        return position == apps.size() ? VIEW_TYPE_ADD : VIEW_TYPE_APP;
    }

    public boolean isAddCardPosition(int position) {
        return position == apps.size();
    }

    public void updateData(List<CustomApp> newApps) {
        this.apps = newApps;
        displayedRemainingSecondsByPkg.clear();
        displayedRelaxedCountByPkg.clear();
        notifyDataSetChanged();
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
                java.util.Collections.swap(apps, i, i + 1);
            }
        } else {
            for (int i = fromPosition; i > toPosition; i--) {
                java.util.Collections.swap(apps, i, i - 1);
            }
        }
        notifyItemMoved(fromPosition, toPosition);
        return true;
    }

    public void refreshCountdowns() {
        if (apps == null || relaxManager == null) {
            return;
        }
        boolean leisureActive = leisureTimeManager != null
                && leisureTimeManager.isAnyLeisureTimeActive();
        for (int i = 0; i < apps.size(); i++) {
            CustomApp app = apps.get(i);
            if (app == null) {
                continue;
            }
            long remainingTime = relaxManager.getAppRemainingTime(app);
            int currentSeconds = (remainingTime > 0 && !leisureActive)
                    ? (int) (remainingTime / 1000) : -1;
            int currentRelaxedCount = relaxManager.getEffectiveRelaxedRemainingCount(app);
            String pkg = app.getPackageName();
            Integer previousSeconds = displayedRemainingSecondsByPkg.get(pkg);
            Integer previousRelaxedCount = displayedRelaxedCountByPkg.get(pkg);
            if (previousSeconds == null || previousSeconds != currentSeconds
                    || previousRelaxedCount == null || previousRelaxedCount != currentRelaxedCount) {
                notifyItemChanged(i, PAYLOAD_COUNTDOWN);
            }
        }
    }

    class AddAppViewHolder extends RecyclerView.ViewHolder {
        private final View addCard;

        AddAppViewHolder(@NonNull View itemView) {
            super(itemView);
            addCard = itemView.findViewById(R.id.card_add_app);
            View.OnClickListener addClickListener = v -> {
                if (addListener != null) {
                    addListener.onAddClick();
                }
            };
            itemView.setOnClickListener(addClickListener);
            addCard.setOnClickListener(addClickListener);
        }

        void bind(boolean centerInRow) {
            android.widget.FrameLayout.LayoutParams layoutParams =
                    (android.widget.FrameLayout.LayoutParams) addCard.getLayoutParams();
            layoutParams.gravity = centerInRow
                    ? android.view.Gravity.CENTER_HORIZONTAL | android.view.Gravity.TOP
                    : android.view.Gravity.START | android.view.Gravity.TOP;
            addCard.setLayoutParams(layoutParams);
        }
    }

    class AppCardViewHolder extends RecyclerView.ViewHolder {
        private final CardView cardView;
        private TextView tvAppName;
        private TextView tvRemainingTime;
        private TextView tvRelaxedCount;
        private ToggleButton toggleMonitor;
        private TextView btnDeleteApp;
        private CustomApp boundApp;

        public AppCardViewHolder(@NonNull View itemView) {
            super(itemView);
            cardView = itemView instanceof CardView ? (CardView) itemView : null;
            tvAppName = itemView.findViewById(R.id.tv_app_name);
            tvRemainingTime = itemView.findViewById(R.id.tv_remaining_time);
            tvRelaxedCount = itemView.findViewById(R.id.tv_relaxed_count);
            toggleMonitor = itemView.findViewById(R.id.toggle_monitor);
            btnDeleteApp = itemView.findViewById(R.id.btn_delete_app);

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

            // 删除按钮点击事件
            if (btnDeleteApp != null) {
                btnDeleteApp.setOnClickListener(v -> {
                    CustomApp app = resolveBoundApp();
                    if (app != null && deleteListener != null) {
                        deleteListener.onDeleteClick(app);
                    }
                });
            }

        }

        private CustomApp resolveBoundApp() {
            int position = getAdapterPosition();
            if (position != RecyclerView.NO_POSITION && apps != null && position < apps.size()) {
                return apps.get(position);
            }
            return boundApp;
        }

        public void bind(CustomApp app) {
            this.boundApp = app;
            if (app == null || relaxManager == null) {
                return;
            }
            
            String appName;
            String packageName;
            
            // 获取APP信息
            appName = app.getAppName();
            packageName = app.getPackageName();
            
            // 设置APP名称
            if (tvAppName != null) {
                tvAppName.setText(appName);
            }

            // 删除按钮仅对手动添加的自定义APP显示
            if (btnDeleteApp != null) {
                boolean isCustom = CustomAppManager.getInstance().isCustomApp(packageName);
                btnDeleteApp.setVisibility(isCustom ? View.VISIBLE : View.GONE);
            }

            // 设置监测开关状态与卡片样式
            boolean isEnabled = relaxManager.shouldMonitorApp(packageName);
            if (toggleMonitor != null) {
                toggleMonitor.setChecked(isEnabled);
            }
            applyCardStyle(isEnabled);

            bindStatusText(app);
        }

        private void applyCardStyle(boolean isEnabled) {
            if (cardView != null) {
                int bgColorRes = isEnabled ? R.color.bg_card : R.color.bg_card_disabled;
                cardView.setCardBackgroundColor(
                        ContextCompat.getColor(itemView.getContext(), bgColorRes));
            }
            if (tvAppName != null) {
                int textColorRes = isEnabled ? R.color.text_primary : R.color.text_secondary;
                tvAppName.setTextColor(
                        ContextCompat.getColor(itemView.getContext(), textColorRes));
            }
        }

        void bindStatusText(CustomApp app) {
            this.boundApp = app;
            if (app == null || relaxManager == null) {
                return;
            }

            long remainingTime = relaxManager.getAppRemainingTime(app);
            int relaxedCount = relaxManager.getAppRelaxedCloseCount(app);
            int remainingCount = relaxManager.getEffectiveRelaxedRemainingCount(app);

            // 休闲时刻期间，个性化界面已有统一倒计时，首页应用卡片内不再单独显示倒计时
            if (leisureTimeManager == null) {
                leisureTimeManager = new LeisureTimeManager(itemView.getContext());
            }
            boolean leisureActive = leisureTimeManager.isAnyLeisureTimeActive();

            int currentSeconds = (remainingTime > 0 && !leisureActive)
                    ? (int) (remainingTime / 1000) : -1;
            String pkg = app.getPackageName();
            displayedRemainingSecondsByPkg.put(pkg, currentSeconds);
            displayedRelaxedCountByPkg.put(pkg, remainingCount);

            if (remainingTime > 0 && !leisureActive) {
                tvRemainingTime.setVisibility(View.VISIBLE);
                tvRemainingTime.setText("倒计时: " + DateUtils.formatRemainingTime(remainingTime));
                tvRemainingTime.setTextColor(
                        ContextCompat.getColor(itemView.getContext(), R.color.accent_countdown));
                tvRelaxedCount.setVisibility(View.GONE);
            } else {
                tvRemainingTime.setVisibility(View.GONE);
                tvRelaxedCount.setVisibility(View.VISIBLE);
                tvRelaxedCount.setText("宽松剩余: " + remainingCount + "次");
            }
        }
    }

}
