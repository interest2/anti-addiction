package com.book.mask.floating;

import android.graphics.PixelFormat;
import android.os.Build;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;

import com.book.mask.config.InputMethodPackageManager;
import com.book.mask.constant.Const;
import com.book.mask.personalize.AppSettingsManager;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;


public class FloatHelper {
    private static final String TAG = "FloatingAccessibility";
    private static final Set<String> KNOWN_INPUT_METHOD_PACKAGES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "com.touchtype.swiftkey",
                    "com.tencent.qqpinyin",
                    "com.samsung.android.honeyboard",
                    "com.baidu.input",
                    "com.baidu.input_hihonor",
                    "com.baidu.input_huawei",
                    "com.baidu.input_mi",
                    "com.baidu.input_oppo",
                    "com.baidu.input_vivo",
                    "com.sohu.inputmethod.sogou",
                    "com.sohu.inputmethod.sogou.xiaomi",
                    "com.sohu.inputmethod.sogou.vivo",
                    "com.sohu.inputmethod.sogou.oppo",
                    "com.iflytek.inputmethod",
                    "com.iflytek.inputmethod.miui",
                    "com.google.android.inputmethod.latin",
                    "com.android.inputmethod.latin",
                    "com.huawei.inputmethod",
                    "com.huawei.secime",
                    "com.hihonor.secime",
                    "com.miui.securityinputmethod",
                    "com.coloros.securitykeyboard",
                    "com.oplus.securitykeyboard",
                    "com.vivo.secime.service",
                    "com.qihoo.inputmethod",
                    "com.oppo.inputmethod",
                    "com.coloros.inputmethod",
                    "com.vivo.inputmethod",
                    "com.bbk.inputmethod"
            )));

    /**
     * 判断是否是输入法应用
     */
    static boolean isInputMethodApp(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return false;
        }
        return InputMethodPackageManager.getInstance().contains(packageName)
                || KNOWN_INPUT_METHOD_PACKAGES.contains(packageName);
    }

    /**
     * 返回兼容 minSdk 24 的悬浮窗窗口类型。
     */
    @SuppressWarnings("deprecation")
    public static int getOverlayWindowType() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private static final class NodeCursor {
        final AccessibilityNodeInfo node;
        final int childCount;
        final int depth;
        final boolean recycleOnPop;
        int nextChildIndex;

        NodeCursor(AccessibilityNodeInfo node, int childCount, int depth, boolean recycleOnPop) {
            this.node = node;
            this.childCount = childCount;
            this.depth = depth;
            this.recycleOnPop = recycleOnPop;
        }
    }

    static String[] parseTargetKeywords(String targetText) {
        if (targetText == null) {
            return new String[0];
        }
        int len = targetText.length();
        int start = 0;
        while (start < len && isKeywordWhitespace(targetText.charAt(start))) {
            start++;
        }
        int end = len;
        while (end > start && isKeywordWhitespace(targetText.charAt(end - 1))) {
            end--;
        }
        if (start >= end) {
            return new String[0];
        }
        String[] rawTokens = targetText.substring(start, end).split("[\\s\\u3000]+");
        int count = 0;
        for (String token : rawTokens) {
            if (!token.isEmpty()) {
                count++;
            }
        }
        if (count == rawTokens.length) {
            return rawTokens;
        }
        String[] result = new String[count];
        int index = 0;
        for (String token : rawTokens) {
            if (!token.isEmpty()) {
                result[index++] = token;
            }
        }
        return result;
    }

    private static boolean isKeywordWhitespace(char ch) {
        return ch <= ' ' || ch == '\u3000';
    }

    private static boolean matchesAnyKeyword(CharSequence rawText, String[] keywords) {
        if (rawText == null || rawText.length() == 0) {
            return false;
        }
        int start = 0;
        int end = rawText.length();
        while (start < end && isKeywordWhitespace(rawText.charAt(start))) {
            start++;
        }
        while (end > start && isKeywordWhitespace(rawText.charAt(end - 1))) {
            end--;
        }
        int trimmedLen = end - start;
        if (trimmedLen <= 0) {
            return false;
        }
        for (String keyword : keywords) {
            if (keyword.length() == trimmedLen && regionMatches(rawText, start, keyword)) {
                return true;
            }
        }
        return false;
    }

    private static boolean regionMatches(CharSequence text, int start, String keyword) {
        for (int i = 0; i < keyword.length(); i++) {
            if (text.charAt(start + i) != keyword.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    /**
     * @param visibleOnly true=宽松匹配，仅可见节点的文字算命中；false=不可见节点的文字也算命中
     */
    static boolean findTargetText(AccessibilityNodeInfo node, String targetText, boolean visibleOnly,
                                  TextScanDiagnostics diagnostics) {
        if (node == null) {
            return false;
        }
        String[] keywords = parseTargetKeywords(targetText);
        if (keywords.length == 0) {
            return false;
        }
        if (matchesTargetNode(node, keywords, visibleOnly, 0, diagnostics)) {
            return true;
        }

        int rootChildCount = node.getChildCount();
        if (rootChildCount <= 0 || Const.TEXT_SCAN_MAX_DEPTH <= 0) {
            return false;
        }

        ArrayDeque<NodeCursor> stack = new ArrayDeque<>();
        stack.push(new NodeCursor(node, rootChildCount, 0, false));
        int visitedNodes = 1;

        try {
            while (!stack.isEmpty()) {
                NodeCursor current = stack.peek();
                if (current.nextChildIndex >= current.childCount
                        || current.depth >= Const.TEXT_SCAN_MAX_DEPTH) {
                    stack.pop();
                    if (current.recycleOnPop) {
                        current.node.recycle();
                    }
                    continue;
                }
                if (visitedNodes >= Const.TEXT_SCAN_MAX_NODES) {
                    Log.w(TAG, "页面节点扫描达到上限 " + Const.TEXT_SCAN_MAX_NODES + "，提前结束本次扫描");
                    return false;
                }

                AccessibilityNodeInfo child = current.node.getChild(current.nextChildIndex++);
                if (child == null) {
                    continue;
                }

                int childDepth = current.depth + 1;
                visitedNodes++;
                boolean matched;
                try {
                    matched = matchesTargetNode(
                            child, keywords, visibleOnly, childDepth, diagnostics);
                } catch (RuntimeException e) {
                    child.recycle();
                    throw e;
                }

                if (matched) {
                    child.recycle();
                    return true;
                }

                if (childDepth < Const.TEXT_SCAN_MAX_DEPTH
                        && visitedNodes < Const.TEXT_SCAN_MAX_NODES) {
                    int grandChildCount;
                    try {
                        grandChildCount = child.getChildCount();
                    } catch (RuntimeException e) {
                        child.recycle();
                        throw e;
                    }
                    if (grandChildCount > 0) {
                        stack.push(new NodeCursor(child, grandChildCount, childDepth, true));
                    } else {
                        child.recycle();
                    }
                } else {
                    child.recycle();
                }
            }
            return false;
        } finally {
            while (!stack.isEmpty()) {
                NodeCursor cursor = stack.pop();
                if (cursor.recycleOnPop) {
                    cursor.node.recycle();
                }
            }
        }
    }

    private static boolean matchesTargetNode(AccessibilityNodeInfo node, String[] keywords,
                                             boolean visibleOnly, int depth,
                                             TextScanDiagnostics diagnostics) {
        // 排查模式下逐节点判定可见性以统计诊断信息；正常模式跳过这次开销，仅匹配可见时才在命中节点再判可见性
        boolean visible = diagnostics != null && node.isVisibleToUser();
        if (diagnostics != null) {
            diagnostics.onNodeVisited(depth, visible);
        }

        boolean textMatched = matchesAnyKeyword(node.getText(), keywords)
                || matchesAnyKeyword(node.getContentDescription(), keywords);

        if (textMatched) {
            if (visibleOnly && diagnostics == null) {
                visible = node.isVisibleToUser();
            }
            // 不可见节点命中且要求可见：忽略该节点，继续往下找
            if (!visibleOnly || visible) {
                if (diagnostics != null) {
                    diagnostics.onTargetHit(depth, visible);
                }
                return true;
            }
        }
        return false;
    }

    public static WindowManager.LayoutParams getLayoutParams(WindowManager windowManager,
                                                              AppSettingsManager appSettingsManager,
                                                              String packageName) {

        // 设置悬浮窗参数
        WindowManager.LayoutParams layoutParams = new WindowManager.LayoutParams();
        layoutParams.type = getOverlayWindowType();
        // 添加FLAG_NOT_FOCUSABLE确保悬浮窗不会获得焦点，避免影响前台应用检测
        // 添加FLAG_NOT_TOUCH_MODAL确保触摸事件可以传递到下层窗口
        // 添加FLAG_NOT_TOUCHABLE确保悬浮窗默认不拦截触摸事件（除了特定区域）
        layoutParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL |
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        layoutParams.format = PixelFormat.TRANSLUCENT;
        layoutParams.gravity = Gravity.LEFT | Gravity.TOP;
        layoutParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;

        // 计算悬浮窗位置和大小
        DisplayMetrics displayMetrics = new DisplayMetrics();
        windowManager.getDefaultDisplay().getMetrics(displayMetrics);

        int screenWidth = displayMetrics.widthPixels;
        int screenHeight = displayMetrics.heightPixels;

        // 设置悬浮窗位置和大小
        int topOffset = appSettingsManager.getAppFloatingTopOffset(packageName);
        int bottomOffset = appSettingsManager.getAppFloatingBottomOffset(packageName);

        layoutParams.x = 0;
        layoutParams.y = topOffset;
        layoutParams.width = screenWidth;
        layoutParams.height = Math.max(1, screenHeight - topOffset - bottomOffset);
        return layoutParams;
    }

    public static boolean isEmpty(CharSequence cs) {
        return cs == null || cs.length() == 0;
    }

}
