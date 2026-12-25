package com.book.mask.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.book.mask.R;
import com.book.mask.constant.Const;
import com.book.mask.personalize.AppSettingsManager;

import java.util.function.IntConsumer;

/**
 * 座右铭自定义字体颜色选择弹窗：
 * 提供实时悬浮窗效果预览、HSV 二维色板、色相彩虹滑条及 #RRGGBB 十六进制输入。
 */
public final class MottoColorPickerDialog {

    private MottoColorPickerDialog() {
    }

    public static void show(
            Context context,
            int initialColor,
            @Nullable String previewText,
            int previewFontSizeSp,
            IntConsumer onColorConfirmed) {
        if (context == null) {
            return;
        }
        float density = context.getResources().getDisplayMetrics().density;
        int startColor = MottoColorUtils.normalizeOpaqueColor(initialColor);
        final float[] hsv = new float[3];
        Color.colorToHSV(startColor, hsv);
        final int[] currentColor = {startColor};
        final boolean[] updatingHex = {false};

        ScrollView scrollView = new ScrollView(context);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(
                dp(density, 20),
                dp(density, 6),
                dp(density, 20),
                dp(density, 12));
        scrollView.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // 1. 所见即所得悬浮窗预览卡片
        LinearLayout previewCard = new LinearLayout(context);
        previewCard.setOrientation(LinearLayout.VERTICAL);
        previewCard.setGravity(Gravity.CENTER);
        previewCard.setPadding(
                dp(density, 14),
                dp(density, 12),
                dp(density, 14),
                dp(density, 12));
        GradientDrawable previewBg = new GradientDrawable();
        previewBg.setCornerRadius(dp(density, 10));
        previewBg.setColor(ContextCompat.getColor(context, R.color.bg_floating_mask));
        previewBg.setStroke(
                Math.max(1, dp(density, 1)),
                ContextCompat.getColor(context, R.color.border_subtle));
        previewCard.setBackground(previewBg);

        TextView previewLabel = new TextView(context);
        previewLabel.setText(R.string.motto_custom_color_preview_label);
        previewLabel.setTextSize(11);
        previewLabel.setTextColor(ContextCompat.getColor(context, R.color.text_tertiary));
        previewLabel.setGravity(Gravity.CENTER);
        previewCard.addView(previewLabel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView previewMotto = new TextView(context);
        String resolvedPreview = previewText != null ? previewText.trim() : "";
        previewMotto.setText(resolvedPreview.isEmpty() ? Const.DEFAULT_STRICT_REMINDER : resolvedPreview);
        int resolvedFontSizeSp = resolvePreviewFontSizeSp(previewFontSizeSp);
        previewMotto.setTextSize(TypedValue.COMPLEX_UNIT_SP, resolvedFontSizeSp);
        previewMotto.setTypeface(Typeface.DEFAULT_BOLD);
        previewMotto.setLetterSpacing(0.06f);
        previewMotto.setLineSpacing(0f, 1.35f);
        previewMotto.setGravity(Gravity.CENTER);
        previewMotto.setMaxLines(2);
        previewMotto.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams previewMottoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        previewMottoLp.topMargin = dp(density, 4);
        previewCard.addView(previewMotto, previewMottoLp);

        LinearLayout.LayoutParams previewCardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        previewCardLp.bottomMargin = dp(density, 12);
        content.addView(previewCard, previewCardLp);

        // 2. HSV 二维饱和度-明度色板
        SatValPaletteView paletteView = new SatValPaletteView(context, density);
        paletteView.setHsv(hsv[0], hsv[1], hsv[2]);
        content.addView(paletteView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(density, 160)));

        // 3. 色相彩虹滑条
        HueSliderView hueSlider = new HueSliderView(context, density);
        hueSlider.setHue(hsv[0]);
        LinearLayout.LayoutParams hueLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(density, 32));
        hueLp.topMargin = dp(density, 12);
        content.addView(hueSlider, hueLp);

        // 4. 十六进制输入行 + 圆形当前色块
        LinearLayout hexRow = new LinearLayout(context);
        hexRow.setOrientation(LinearLayout.HORIZONTAL);
        hexRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hexRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        hexRowLp.topMargin = dp(density, 14);

        View colorSwatch = new View(context);
        hexRow.addView(colorSwatch, new LinearLayout.LayoutParams(
                dp(density, 28),
                dp(density, 28)));

        TextView hexLabel = new TextView(context);
        hexLabel.setText("十六进制");
        hexLabel.setTextSize(14);
        hexLabel.setTextColor(ContextCompat.getColor(context, R.color.text_secondary));
        LinearLayout.LayoutParams hexLabelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        hexLabelLp.setMarginStart(dp(density, 10));
        hexRow.addView(hexLabel, hexLabelLp);

        TextView hashPrefix = new TextView(context);
        hashPrefix.setText("#");
        hashPrefix.setTextSize(16);
        hashPrefix.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        hashPrefix.setTextColor(ContextCompat.getColor(context, R.color.text_primary));
        LinearLayout.LayoutParams hashLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        hashLp.setMarginStart(dp(density, 8));
        hexRow.addView(hashPrefix, hashLp);

        EditText hexInput = new EditText(context);
        hexInput.setBackgroundResource(R.drawable.bg_input_box);
        hexInput.setSingleLine(true);
        hexInput.setTextSize(15);
        hexInput.setTypeface(Typeface.MONOSPACE);
        hexInput.setTextColor(ContextCompat.getColor(context, R.color.text_primary));
        hexInput.setHintTextColor(ContextCompat.getColor(context, R.color.text_tertiary));
        hexInput.setHint(R.string.motto_custom_color_hex_hint);
        hexInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        hexInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        hexInput.setPadding(
                dp(density, 10),
                dp(density, 8),
                dp(density, 10),
                dp(density, 8));
        hexInput.setFilters(new InputFilter[]{
                new StripHashAndWhitespaceFilter(),
                new InputFilter.LengthFilter(6)
        });
        LinearLayout.LayoutParams hexInputLp = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f);
        hexInputLp.setMarginStart(dp(density, 4));
        hexRow.addView(hexInput, hexInputLp);

        content.addView(hexRow, hexRowLp);

        int swatchBorderColor = ContextCompat.getColor(context, R.color.swatch_border_unselected);
        int swatchBorderWidth = Math.max(1, dp(density, 1));
        Runnable refreshPreviewAndSwatch = () -> {
            GradientDrawable swatchBg = new GradientDrawable();
            swatchBg.setShape(GradientDrawable.OVAL);
            swatchBg.setColor(currentColor[0]);
            swatchBg.setStroke(swatchBorderWidth, swatchBorderColor);
            colorSwatch.setBackground(swatchBg);
            previewMotto.setTextColor(
                    AppThemeManager.adaptMottoColorForTheme(context, currentColor[0]));
        };

        Runnable syncHexFromColor = () -> {
            updatingHex[0] = true;
            hexInput.setError(null);
            String digits = MottoColorUtils.formatHexDigits(currentColor[0]);
            hexInput.setText(digits);
            hexInput.setSelection(digits.length());
            updatingHex[0] = false;
        };

        paletteView.setOnSatValChangedListener((sat, val) -> {
            hsv[1] = sat;
            hsv[2] = val;
            currentColor[0] = MottoColorUtils.normalizeOpaqueColor(Color.HSVToColor(hsv));
            refreshPreviewAndSwatch.run();
            syncHexFromColor.run();
        });

        hueSlider.setOnHueChangedListener(hue -> {
            hsv[0] = hue;
            paletteView.setHue(hue);
            currentColor[0] = MottoColorUtils.normalizeOpaqueColor(Color.HSVToColor(hsv));
            refreshPreviewAndSwatch.run();
            syncHexFromColor.run();
        });

        hexInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (updatingHex[0]) {
                    return;
                }
                hexInput.setError(null);
                String text = s != null ? s.toString().trim() : "";
                if (text.length() != 6) {
                    return;
                }
                Integer parsed = MottoColorUtils.parseHexColor(text);
                if (parsed == null) {
                    return;
                }
                currentColor[0] = parsed;
                Color.colorToHSV(parsed, hsv);
                paletteView.setHsv(hsv[0], hsv[1], hsv[2]);
                hueSlider.setHue(hsv[0]);
                refreshPreviewAndSwatch.run();
            }
        });

        refreshPreviewAndSwatch.run();
        syncHexFromColor.run();

        AlertDialog.Builder builder = new AlertDialog.Builder(context)
                .setView(scrollView)
                .setPositiveButton("确定", null)
                .setNegativeButton("取消", null);
        AlertDialog dialog = DialogHeaderHelper.createClosable(
                builder, R.string.motto_custom_color_title);

        dialog.setOnShowListener(ignored -> {
            Button positiveButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            positiveButton.setOnClickListener(v -> {
                Integer parsed = MottoColorUtils.parseHexColor(hexInput.getText().toString());
                if (parsed == null) {
                    UiFeedback.showInputError(
                            hexInput,
                            context.getString(R.string.motto_custom_color_invalid_hex));
                    return;
                }
                currentColor[0] = MottoColorUtils.normalizeOpaqueColor(parsed);
                if (onColorConfirmed != null) {
                    onColorConfirmed.accept(currentColor[0]);
                }
                dialog.dismiss();
            });
            hexInput.setOnEditorActionListener((v, actionId, event) -> {
                if (actionId == EditorInfo.IME_ACTION_DONE
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    positiveButton.performClick();
                    return true;
                }
                return false;
            });
        });

        dialog.show();
    }

    static int resolvePreviewFontSizeSp(int fontSizeSp) {
        if (fontSizeSp <= 0) {
            return AppSettingsManager.DEFAULT_STRICT_REMINDER_FONT_SIZE;
        }
        return Math.max(
                AppSettingsManager.MIN_STRICT_REMINDER_FONT_SIZE,
                Math.min(AppSettingsManager.MAX_STRICT_REMINDER_FONT_SIZE, fontSizeSp));
    }

    private static int dp(float density, int value) {
        return Math.round(density * value);
    }

    /**
     * 过滤掉空白字符和前导 '#'，便于用户粘贴 "#FF6B35" 时不丢失末位字符。
     */
    private static final class StripHashAndWhitespaceFilter implements InputFilter {
        @Override
        public CharSequence filter(
                CharSequence source,
                int start,
                int end,
                Spanned dest,
                int dstart,
                int dend) {
            if (source == null || start >= end) {
                return null;
            }
            StringBuilder out = new StringBuilder(end - start);
            boolean modified = false;
            for (int i = start; i < end; i++) {
                char c = source.charAt(i);
                if (Character.isWhitespace(c) || c == '#') {
                    modified = true;
                    continue;
                }
                out.append(c);
            }
            return modified ? out.toString() : null;
        }
    }

    /**
     * 二维饱和度-明度（S-V）色板。
     */
    private static final class SatValPaletteView extends View {

        interface OnSatValChangedListener {
            void onChanged(float sat, float val);
        }

        private final float density;
        private final float cornerRadius;
        private final float thumbRadius;
        private final Paint satPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint valPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbOuterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbInnerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clipPath = new Path();
        private final RectF rect = new RectF();
        private final int borderColor;
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private float hue = 0f;
        private float sat = 1f;
        private float val = 1f;
        private boolean shadersDirty = true;
        private OnSatValChangedListener listener;

        SatValPaletteView(Context context, float density) {
            super(context);
            this.density = density;
            this.cornerRadius = 8f * density;
            this.thumbRadius = 9f * density;
            this.borderColor = ContextCompat.getColor(context, R.color.border_subtle);

            thumbOuterPaint.setStyle(Paint.Style.STROKE);
            thumbOuterPaint.setStrokeWidth(2.5f * density);
            thumbOuterPaint.setColor(Color.WHITE);

            thumbInnerPaint.setStyle(Paint.Style.STROKE);
            thumbInnerPaint.setStrokeWidth(1.2f * density);
            thumbInnerPaint.setColor(0xCC202020);

            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(Math.max(1f, density));
            borderPaint.setColor(borderColor);
        }

        void setOnSatValChangedListener(OnSatValChangedListener listener) {
            this.listener = listener;
        }

        void setHue(float hue) {
            float clamped = clampHue(hue);
            if (Math.abs(this.hue - clamped) > 0.001f) {
                this.hue = clamped;
                this.shadersDirty = true;
                invalidate();
            }
        }

        void setHsv(float hue, float sat, float val) {
            this.hue = clampHue(hue);
            this.sat = clamp01(sat);
            this.val = clamp01(val);
            this.shadersDirty = true;
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            rect.set(0, 0, w, h);
            clipPath.reset();
            clipPath.addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW);
            shadersDirty = true;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            if (shadersDirty) {
                int pureHue = Color.HSVToColor(new float[]{hue, 1f, 1f});
                satPaint.setShader(new LinearGradient(
                        0, 0, w, 0, Color.WHITE, pureHue, Shader.TileMode.CLAMP));
                valPaint.setShader(new LinearGradient(
                        0, 0, 0, h, Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP));
                shadersDirty = false;
            }

            int save = canvas.save();
            canvas.clipPath(clipPath);
            canvas.drawRect(rect, satPaint);
            canvas.drawRect(rect, valPaint);
            canvas.restoreToCount(save);

            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, borderPaint);

            float cx = sat * w;
            float cy = (1f - val) * h;
            // 略微内缩绘制，避免边缘处圆环被过度裁剪
            cx = Math.max(thumbRadius * 0.6f, Math.min(w - thumbRadius * 0.6f, cx));
            cy = Math.max(thumbRadius * 0.6f, Math.min(h - thumbRadius * 0.6f, cy));
            canvas.drawCircle(cx, cy, thumbRadius, thumbOuterPaint);
            canvas.drawCircle(cx, cy, thumbRadius - 1.2f * density, thumbInnerPaint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                updateFromTouch(event.getX(), event.getY());
                return true;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                updateFromTouch(event.getX(), event.getY());
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                if (action == MotionEvent.ACTION_UP) {
                    performClick();
                }
                return true;
            }
            return super.onTouchEvent(event);
        }

        @Override
        public boolean performClick() {
            return super.performClick();
        }

        private void updateFromTouch(float x, float y) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            sat = clamp01(x / w);
            val = clamp01(1f - (y / h));
            invalidate();
            if (listener != null) {
                listener.onChanged(sat, val);
            }
        }
    }

    /**
     * 一维色相（Hue）彩虹滑条。
     */
    private static final class HueSliderView extends View {

        interface OnHueChangedListener {
            void onChanged(float hue);
        }

        private static final int[] RAINBOW_COLORS = {
                0xFFFF0000,
                0xFFFFFF00,
                0xFF00FF00,
                0xFF00FFFF,
                0xFF0000FF,
                0xFFFF00FF,
                0xFFFF0000
        };

        private final float barHeight;
        private final float barCorner;
        private final float thumbRadius;
        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbOuterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbInnerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF barRect = new RectF();

        private float hue = 0f;
        private OnHueChangedListener listener;

        HueSliderView(Context context, float density) {
            super(context);
            this.barHeight = 16f * density;
            this.barCorner = 8f * density;
            this.thumbRadius = 11f * density;

            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(Math.max(1f, density));
            borderPaint.setColor(ContextCompat.getColor(context, R.color.border_subtle));

            thumbFillPaint.setStyle(Paint.Style.FILL);

            thumbOuterPaint.setStyle(Paint.Style.STROKE);
            thumbOuterPaint.setStrokeWidth(2.5f * density);
            thumbOuterPaint.setColor(Color.WHITE);

            thumbInnerPaint.setStyle(Paint.Style.STROKE);
            thumbInnerPaint.setStrokeWidth(1.2f * density);
            thumbInnerPaint.setColor(0x99202020);
        }

        void setOnHueChangedListener(OnHueChangedListener listener) {
            this.listener = listener;
        }

        void setHue(float hue) {
            this.hue = clampHue(hue);
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            float top = (h - barHeight) / 2f;
            float horizontalInset = thumbRadius;
            barRect.set(horizontalInset, top, Math.max(horizontalInset, w - horizontalInset), top + barHeight);
            if (barRect.width() > 0) {
                barPaint.setShader(new LinearGradient(
                        barRect.left, 0, barRect.right, 0, RAINBOW_COLORS, null, Shader.TileMode.CLAMP));
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (barRect.width() <= 0) {
                return;
            }
            canvas.drawRoundRect(barRect, barCorner, barCorner, barPaint);
            canvas.drawRoundRect(barRect, barCorner, barCorner, borderPaint);

            float fraction = clamp01(hue / 360f);
            float cx = barRect.left + fraction * barRect.width();
            float cy = getHeight() / 2f;
            thumbFillPaint.setColor(Color.HSVToColor(new float[]{hue, 1f, 1f}));
            canvas.drawCircle(cx, cy, thumbRadius, thumbFillPaint);
            canvas.drawCircle(cx, cy, thumbRadius, thumbOuterPaint);
            canvas.drawCircle(cx, cy, thumbRadius + 0.6f, thumbInnerPaint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                updateFromTouch(event.getX());
                return true;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                updateFromTouch(event.getX());
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                if (action == MotionEvent.ACTION_UP) {
                    performClick();
                }
                return true;
            }
            return super.onTouchEvent(event);
        }

        @Override
        public boolean performClick() {
            return super.performClick();
        }

        private void updateFromTouch(float x) {
            float width = barRect.width();
            if (width <= 0) {
                return;
            }
            float fraction = clamp01((x - barRect.left) / width);
            hue = fraction * 360f;
            invalidate();
            if (listener != null) {
                listener.onChanged(hue);
            }
        }
    }

    private static float clamp01(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    private static float clampHue(float hue) {
        float mod = hue % 360f;
        return mod < 0f ? mod + 360f : mod;
    }
}
