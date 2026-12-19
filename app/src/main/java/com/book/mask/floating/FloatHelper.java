package com.book.mask.floating;

import android.graphics.PixelFormat;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;

import com.book.mask.config.InputMethodPackageManager;
import com.book.mask.constant.Const;
import com.book.mask.personalize.AppSettingsManager;

import java.util.ArrayDeque;


public class FloatHelper {
    private static final String TAG = "FloatingAccessibility";

    /**
     * 判断是否是输入法应用
     */
    static boolean isInputMethodApp(String packageName) {
        // 输入法特殊包名列表（含input的包名直接放行，详见方法后的注释）
        String[] inputMethodPackages = {
                "com.touchtype.swiftkey",    // SwiftKey
                "com.tencent.qqpinyin",      // QQ输入法
                "com.samsung.android.honeyboard" // 三星输入法
        };

        for (String inputMethodPackage : inputMethodPackages) {
            if (packageName.contains("input") || packageName.contains(inputMethodPackage)) {
                return true;
            }
        }

        return InputMethodPackageManager.getInstance().contains(packageName);
//        "com.baidu.input",           // 百度输入法
//        "com.baidu.input_hihonor",   // 荣耀百度输入法
//        "com.sohu.inputmethod.sogou", // 搜狗输入法
//        "com.iflytek.inputmethod",   // 讯飞输入法
//        "com.google.android.inputmethod.latin", // Google输入法
//        "com.android.inputmethod.latin", // 系统输入法
//        "com.huawei.inputmethod",    // 华为输入法
//        "com.xiaomi.inputmethod",    // 小米输入法
//        "com.qihoo.inputmethod",     // 360输入法
//        "com.oppo.inputmethod",      // OPPO输入法
//        "com.coloros.inputmethod",   // ColorOS输入法
//        "com.vivo.inputmethod",      // vivo输入法
//        "com.bbk.inputmethod"       // vivo输入法（旧版本）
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
        layoutParams.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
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
