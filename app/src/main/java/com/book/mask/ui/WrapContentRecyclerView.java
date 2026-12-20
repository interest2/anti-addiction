package com.book.mask.ui;

import android.content.Context;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

/**
 * 嵌入 ScrollView / NestedScrollView 且自身禁止纵向滚动的 RecyclerView。
 *
 * <p>在 targetSdk >= 23 下，外层 LinearLayout 可能将「剩余视口高度（非 0 值）」
 * 作为 {@code MeasureSpec(size > 0, UNSPECIFIED)} 传入，导致 RecyclerView 的
 * {@code LayoutManager.resolveIsInfinite()} 误判为 {@code false}，只排版视口内可见行，
 * 底部卡片被丢弃且外层滚动容器无法滚动。这里强制以 {@code size = 0} 的
 * {@code UNSPECIFIED} 规格测量，确保始终完整测量全部子项。
 */
public class WrapContentRecyclerView extends RecyclerView {

    public WrapContentRecyclerView(@NonNull Context context) {
        super(context);
    }

    public WrapContentRecyclerView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public WrapContentRecyclerView(
            @NonNull Context context,
            @Nullable AttributeSet attrs,
            int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int infiniteHeightSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        super.onMeasure(widthSpec, infiniteHeightSpec);
    }
}
