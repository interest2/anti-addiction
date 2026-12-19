package com.book.mask.config;

import android.content.Context;
import android.util.Log;

import com.book.mask.personalize.RelaxManager;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.tencent.mmkv.MMKV;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;

public class CustomAppManager {
    private static final String TAG = "CustomAppManager";

    public static final String PREF_NAME = "custom_apps";
    public static final String KEY_CUSTOM_APPS = "custom_apps_list";
    public static final String KEY_DEFAULT_APP_MODIFY = "predefined_apps_modifications";
    public static final String KEY_APP_ORDER = "app_package_order";

    /*预置支持 APP 的包名常量*/
    public static final String XHS_PACKAGE = "com.xingin.xhs";
    public static final String WECHAT_PACKAGE = "com.tencent.mm";
    public static final String ZHIHU_PACKAGE = "com.zhihu.android";
    public static final String DOUYIN_PACKAGE = "com.ss.android.ugc.aweme";
    public static final String BILI_PACKAGE = "tv.danmaku.bili";
    public static final String ALIPAY_PACKAGE = "com.eg.android.AlipayGphone";
    private static CustomAppManager instance;
    private final Context context;
    private MMKV mmkv;
    private final Gson gson;
    private List<CustomApp> customApps;
    
    // 预定义的应用列表：只读模板，作为「真正的默认值」来源，永不就地改写。
    private static final List<CustomApp> PREDEFINED_APPS = new ArrayList<>();
    // 对外服务/查找用的可变副本（一次性由模板深拷贝而来）。编辑预定义 APP 时改写的是副本，
    // 静态模板保持纯净；且副本实例稳定（每次返回同一对象），不破坏依赖引用相等的运行时判断。
    private final List<CustomApp> defaultApps = buildDefaultApps();
    // 预定义APP的修改记录
    private List<CustomApp> predefinedAppModifications;
    // 首页卡片展示顺序（包名列表）
    private List<String> appPackageOrder;

    private static List<CustomApp> buildDefaultApps() {
        List<CustomApp> copies = new ArrayList<>();
        for (CustomApp template : PREDEFINED_APPS) {
            copies.add(new CustomApp(template));
        }
        return copies;
    }

    static {
        // 初始化预定义应用
        PREDEFINED_APPS.add(new CustomApp("小红书", XHS_PACKAGE, "发现", 2));
        PREDEFINED_APPS.add(new CustomApp("哔哩哔哩", BILI_PACKAGE, "推荐", 2));
        PREDEFINED_APPS.add(new CustomApp("抖音", DOUYIN_PACKAGE, "推荐 精选 热点", 1));
        PREDEFINED_APPS.add(new CustomApp("知乎", ZHIHU_PACKAGE, "热榜", 1));
        PREDEFINED_APPS.add(new CustomApp("支付宝", ALIPAY_PACKAGE, "行情 持有", 1));
        PREDEFINED_APPS.add(new CustomApp("微信", WECHAT_PACKAGE, "微信关键词不起作用", 2));
    }

    private CustomAppManager(Context context) {
        this.context = context.getApplicationContext();
        this.mmkv = MMKV.mmkvWithID(PREF_NAME);
        this.gson = new Gson();
        loadCustomApps();
        loadPredefinedAppModifications();
        loadAppPackageOrder();
    }

    public static synchronized CustomAppManager getInstance() {
        if (instance == null) {
            throw new IllegalStateException(
                    "CustomAppManager must be initialized from Application before use");
        }
        return instance;
    }
    
    /**
     * 初始化 CustomAppManager。应由 Application.onCreate() 在任何组件启动前调用。
     */
    public static synchronized void initialize(Context context) {
        if (context == null) {
            throw new IllegalArgumentException("context must not be null");
        }
        if (instance == null) {
            instance = new CustomAppManager(context);
        }
    }

    /**
     * 添加自定义APP
     */
    public synchronized boolean addCustomApp(String appName, String packageName, String targetWord,
                                int relaxedLimitCount) {
        return addCustomApp(appName, packageName, targetWord, relaxedLimitCount, false);
    }

    public synchronized boolean addCustomApp(String appName, String packageName, String targetWord,
                                int relaxedLimitCount, boolean globalBlock) {
        return addCustomApp(appName, packageName, targetWord, relaxedLimitCount, globalBlock, null);
    }

    /**
     * @param looseMatch 宽松匹配；null 表示不显式设置，按包名取默认值
     */
    public synchronized boolean addCustomApp(String appName, String packageName, String targetWord,
                                int relaxedLimitCount, boolean globalBlock, Boolean looseMatch) {
        // 入口清洗：去除零宽字符等不可见字符，并校验包名合法性
        String cleanedPkg = sanitizePackageName(packageName);
        if (!isValidPackageName(cleanedPkg)) {
            Log.w(TAG, "Reject invalid package name: original=[" + packageName
                    + "] cleaned=[" + cleanedPkg + "]");
            return false;
        }
        if (!cleanedPkg.equals(packageName)) {
            Log.w(TAG, "Sanitized package name on add: [" + packageName + "] -> [" + cleanedPkg + "]");
        }
        packageName = cleanedPkg;

        // 检查包名是否已存在
        if (isPackageNameExists(packageName)) {
            Log.w(TAG, "Package name already exists: " + packageName);
            return false;
        }

        // 创建新的自定义APP
        CustomApp newApp = new CustomApp(
                appName, packageName, targetWord, relaxedLimitCount, globalBlock, looseMatch);
        customApps.add(newApp);

        // 保存到MMKV
        saveCustomApps();

        Log.d(TAG, "Added custom app: " + appName + " (" + packageName + ")");
        return true;
    }

    /**
     * 新增或原地更新自定义 APP（预定义 APP 返回 false，不在此修改）。
     * 用于备份导入时同步已有自定义 APP 的名称、关键词、宽松次数上限、全局屏蔽与宽松匹配设置。
     */
    public synchronized boolean upsertCustomApp(String appName, String packageName, String targetWord,
                                   int relaxedLimitCount, boolean globalBlock, Boolean looseMatch) {
        String cleanedPkg = sanitizePackageName(packageName);
        if (!isValidPackageName(cleanedPkg)) {
            Log.w(TAG, "Reject invalid package name on upsert: original=[" + packageName
                    + "] cleaned=[" + cleanedPkg + "]");
            return false;
        }
        for (CustomApp predefinedApp : defaultApps) {
            if (cleanedPkg.equals(predefinedApp.getPackageName())) {
                return false;
            }
        }
        for (int i = 0; i < customApps.size(); i++) {
            CustomApp existing = customApps.get(i);
            if (existing != null && cleanedPkg.equals(existing.getPackageName())) {
                int clampedLimit = CustomApp.clampRelaxedLimitCount(relaxedLimitCount);
                String effectiveName = (appName != null && !appName.trim().isEmpty())
                        ? appName
                        : existing.getAppName();
                if (effectiveName.equals(existing.getAppName())) {
                    existing.setTargetWord(targetWord);
                    existing.setRelaxedLimitCount(clampedLimit);
                    existing.setGlobalBlock(globalBlock);
                    if (looseMatch != null) {
                        existing.setLooseMatch(looseMatch);
                    }
                } else {
                    Boolean effectiveLooseMatch =
                            looseMatch != null ? looseMatch : existing.getLooseMatchSetting();
                    customApps.set(i, new CustomApp(
                            effectiveName, cleanedPkg, targetWord,
                            clampedLimit, globalBlock, effectiveLooseMatch));
                }
                saveCustomApps();
                Log.d(TAG, "Updated existing custom app on upsert: " + effectiveName + " (" + cleanedPkg + ")");
                return true;
            }
        }
        return addCustomApp(appName, cleanedPkg, targetWord, relaxedLimitCount, globalBlock, looseMatch);
    }

    /**
     * 清洗包名：白名单方案，仅保留 [a-zA-Z0-9._]，杜绝零宽 / 控制 / 同形字符
     */
    private static String sanitizePackageName(String pkg) {
        if (pkg == null) return "";
        return pkg.replaceAll("[^a-zA-Z0-9._]", "");
    }

    /**
     * 校验包名是否符合 Android 规则：
     * 至少含一个点，每段以字母开头，仅含字母数字下划线
     */
    private static boolean isValidPackageName(String pkg) {
        return pkg != null && pkg.matches("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$");
    }
    
    /**
     * 获取所有APP（包括预定义和自定义），按用户保存的卡片顺序排列。
     */
    public synchronized List<CustomApp> getAllApps() {
        java.util.Map<String, CustomApp> byPackage = new java.util.LinkedHashMap<>();
        // 添加预定义应用（优先使用修改后的版本，保持实例引用稳定）
        for (CustomApp predefinedApp : defaultApps) {
            CustomApp modifiedApp = getModifiedPredefinedApp(predefinedApp.getPackageName());
            CustomApp effective = modifiedApp != null ? modifiedApp : predefinedApp;
            byPackage.put(effective.getPackageName(), effective);
        }
        // 添加自定义应用
        for (CustomApp customApp : customApps) {
            if (customApp != null && customApp.getPackageName() != null) {
                byPackage.put(customApp.getPackageName(), customApp);
            }
        }

        List<CustomApp> ordered = new ArrayList<>(byPackage.size());
        if (appPackageOrder != null) {
            for (String pkg : appPackageOrder) {
                CustomApp app = byPackage.remove(pkg);
                if (app != null) {
                    ordered.add(app);
                }
            }
        }
        ordered.addAll(byPackage.values());
        Log.d(TAG, "customApps: " + customApps);
        return ordered;
    }

    /**
     * 获取当前所有 APP 按展示顺序排列的包名列表。
     */
    public synchronized List<String> getCurrentAppOrderPackages() {
        List<CustomApp> allApps = getAllApps();
        List<String> packages = new ArrayList<>(allApps.size());
        for (CustomApp app : allApps) {
            if (app != null && app.getPackageName() != null) {
                packages.add(app.getPackageName());
            }
        }
        return packages;
    }

    /**
     * 更新并持久化首页卡片顺序（按包名列表）。
     */
    public synchronized void updateAppOrder(List<String> orderedPackages) {
        this.appPackageOrder = normalizePackageOrder(orderedPackages, true);
        saveAppPackageOrder();
    }

    /**
     * 根据当前卡片列表顺序持久化首页卡片顺序。
     */
    public synchronized void updateAppOrderFromApps(List<CustomApp> orderedApps) {
        List<String> packages = new ArrayList<>();
        if (orderedApps != null) {
            for (CustomApp app : orderedApps) {
                if (app != null && app.getPackageName() != null) {
                    packages.add(app.getPackageName());
                }
            }
        }
        updateAppOrder(packages);
    }
    
    /**
     * 根据包名获取APP
     */
    public synchronized CustomApp getAppByPackageName(String packageName) {
        if (packageName == null) {
            return null;
        }
        // 先检查预定义应用的修改版本
        CustomApp modifiedApp = getModifiedPredefinedApp(packageName);
        if (modifiedApp != null) {
            return modifiedApp;
        }
        
        // 再检查原始预定义应用
        for (CustomApp app : defaultApps) {
            if (packageName.equals(app.getPackageName())) {
                return app;
            }
        }
        
        // 最后检查自定义应用
        for (CustomApp app : customApps) {
            if (app != null && packageName.equals(app.getPackageName())) {
                return app;
            }
        }
        return null;
    }
    
    /**
     * 检测包名对应的支持APP（统一使用CustomApp）
     * @param packageName 包名
     * @param relaxManager 用于检查监测开关状态
     * @return 支持的APP，如果不支持或监测关闭则返回null
     */
    public synchronized CustomApp detectSupportedApp(String packageName, RelaxManager relaxManager) {
        // 检查所有APP（包括预定义和自定义）
        try {
            CustomApp app = getAppByPackageName(packageName);
            
            if (app != null) {
                // 检查该APP的监测开关状态
                if (relaxManager != null && !relaxManager.shouldMonitorApp(packageName)) {
                    Log.d("CustomAppManager", "APP " + app.getAppName() + " 监测已关闭，跳过检测");
                    return null;
                }
                return app;
            }
        } catch (Exception e) {
            Log.w("CustomAppManager", "检查APP时出错", e);
        }
        
        return null;
    }
    
    /**
     * 获取当前活跃的APP
     * @return 当前活跃的APP，如果没有则返回null
     */
    public CustomApp getCurrentActiveApp() {
        return Share.currentApp;
    }

    /**
     * 判断是否为用户手动添加的自定义APP（非预定义）
     */
    public synchronized boolean isCustomApp(String packageName) {
        if (packageName == null) return false;
        for (CustomApp predefinedApp : defaultApps) {
            if (packageName.equals(predefinedApp.getPackageName())) {
                return false;
            }
        }
        for (CustomApp app : customApps) {
            if (app != null && packageName.equals(app.getPackageName())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 删除用户手动添加的自定义APP（预定义APP不可删除）
     */
    public synchronized boolean removeCustomApp(String packageName) {
        if (packageName == null) return false;
        boolean removed = false;
        for (int i = customApps.size() - 1; i >= 0; i--) {
            CustomApp app = customApps.get(i);
            if (app != null && packageName.equals(app.getPackageName())) {
                customApps.remove(i);
                removed = true;
            }
        }
        if (removed) {
            saveCustomApps();
            if (appPackageOrder != null && appPackageOrder.remove(packageName)) {
                saveAppPackageOrder();
            }
            Log.d(TAG, "Removed custom app: " + packageName);
        }
        return removed;
    }

    /**
     * 检查包名是否已存在（包括预定义和自定义APP）
     */
    public synchronized boolean isPackageNameExists(String packageName) {
        if (packageName == null) return false;
        // 检查预定义应用
        for (CustomApp app : defaultApps) {
            if (packageName.equals(app.getPackageName())) {
                return true;
            }
        }
        // 检查自定义应用
        for (CustomApp app : customApps) {
            if (app != null && packageName.equals(app.getPackageName())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 从MMKV加载自定义APP
     */
    private void loadCustomApps() {
        if (mmkv == null) {
            // MMKV 不可用时保留空列表，避免后续读取触发空指针。
            customApps = new ArrayList<>();
            return;
        }

        String json = mmkv.getString(KEY_CUSTOM_APPS, "[]");
        try {
            Type type = new TypeToken<List<CustomApp>>(){}.getType();
            customApps = gson.fromJson(json, type);
            if (customApps == null) {
                customApps = new ArrayList<>();
            }
        } catch (Exception e) {
            Log.e("CustomAppManager", "Error loading custom apps", e);
            customApps = new ArrayList<>();
        }

        // 存量清洗：修复历史脏数据（含零宽字符等不可见字符的旧记录）
        if (sanitizeAppListInPlace(customApps, "customApps")) {
            saveCustomApps();
        }
    }

    /**
     * 对列表中的 CustomApp 做包名清洗，发现脏数据时原地替换为重建后的对象。
     * @return 是否发生过清洗（true 表示需要回写存储）
     */
    private boolean sanitizeAppListInPlace(List<CustomApp> apps, String tagForLog) {
        boolean dirty = false;
        for (int i = 0; i < apps.size(); i++) {
            CustomApp app = apps.get(i);
            if (app == null) continue;
            String original = app.getPackageName();
            String cleaned = sanitizePackageName(original);
            if (!cleaned.equals(original)) {
                Log.w(TAG, "Cleaning dirty packageName in " + tagForLog
                        + ": [" + original + "] -> [" + cleaned + "]");
                // packageName 是 final，需要重建对象
                CustomApp rebuilt = new CustomApp(
                        app.getAppName(), cleaned, app.getTargetWord(), app.getRelaxedLimitCount(),
                        app.isGlobalBlock(), app.getLooseMatchSetting());
                apps.set(i, rebuilt);
                dirty = true;
            }
        }
        return dirty;
    }

    /**
     * 保存自定义APP到MMKV
     */
    private void saveCustomApps() {
        if (mmkv == null) {
            Log.w("CustomAppManager", "MMKV is null, attempting to reinitialize...");
            try {
                mmkv = MMKV.mmkvWithID(PREF_NAME);
                Log.i("CustomAppManager", "Successfully reinitialized MMKV");
            } catch (Exception e) {
                Log.e("CustomAppManager", "Failed to reinitialize MMKV", e);
                return;
            }
        }
        
        try {
            String json = gson.toJson(customApps);
            mmkv.putString(KEY_CUSTOM_APPS, json).commit();
            
            // 验证保存是否成功 - 从MMKV读取内容
            String savedJson = mmkv.getString(KEY_CUSTOM_APPS, null);
            if (savedJson != null && savedJson.equals(json)) {
                Log.d(TAG, "Custom apps saved successfully. Data verified.");
                Log.d(TAG, "Saved data: " + savedJson);
            } else {
                Log.e(TAG, "Failed to save custom apps - verification failed");
                Log.e(TAG, "Expected: " + json);
                Log.e(TAG, "Actual: " + savedJson);
            }
        } catch (Exception e) {
            Log.e("CustomAppManager", "Error saving custom apps", e);
        }
    }
    
    /**
     * 保存自定义APP的更改（公共方法）
     */
    public synchronized void saveCustomAppsChanges() {
        saveCustomApps();
    }

    /**
     * 持久化对某个 APP 字段（关键词 / 宽松次数等）的修改，自动按 APP 种别选择存储：
     * 用户自定义 APP 写回 {@link #KEY_CUSTOM_APPS}，预定义 APP 写入其修改记录
     * {@link #KEY_DEFAULT_APP_MODIFY}。避免调用方误用单一保存路径而导致某类 APP 的
     * 修改不落盘（进而备份导出丢失）。
     */
    public synchronized void persistAppChange(CustomApp app) {
        if (app == null) return;
        if (isCustomApp(app.getPackageName())) {
            saveCustomApps();
        } else {
            updatePredefinedApp(app);
        }
    }
    
    /**
     * 更新预定义APP（保存修改）
     */
    public synchronized void updatePredefinedApp(CustomApp modifiedApp) {
        if (modifiedApp == null) {
            return;
        }
        // 入口清洗：拒绝带不可见字符的脏数据
        String pkg = modifiedApp.getPackageName();
        String cleanedPkg = sanitizePackageName(pkg);
        if (!isValidPackageName(cleanedPkg) || !cleanedPkg.equals(pkg)) {
            Log.w(TAG, "Reject updatePredefinedApp with invalid/dirty package name: original=["
                    + pkg + "] cleaned=[" + cleanedPkg + "]");
            return;
        }

        // 检查是否是预定义APP
        boolean isPredefined = false;
        for (CustomApp predefinedApp : defaultApps) {
            if (predefinedApp.getPackageName().equals(modifiedApp.getPackageName())) {
                isPredefined = true;
                break;
            }
        }
        
        if (isPredefined) {
            // 更新或添加修改记录
            boolean found = false;
            for (int i = 0; i < predefinedAppModifications.size(); i++) {
                CustomApp existing = predefinedAppModifications.get(i);
                if (existing != null && modifiedApp.getPackageName().equals(existing.getPackageName())) {
                    predefinedAppModifications.set(i, modifiedApp);
                    found = true;
                    break;
                }
            }
            
            if (!found) {
                predefinedAppModifications.add(modifiedApp);
            }
            
            // 保存修改
            savePredefinedAppModifications();
        }
    }
    
    /**
     * 获取修改后的预定义APP
     */
    private CustomApp getModifiedPredefinedApp(String packageName) {
        if (packageName == null) {
            return null;
        }
        for (CustomApp modifiedApp : predefinedAppModifications) {
            if (modifiedApp != null && packageName.equals(modifiedApp.getPackageName())) {
                return modifiedApp;
            }
        }
        return null;
    }
    
    /**
     * 加载预定义APP的修改记录
     */
    private void loadPredefinedAppModifications() {
        if (mmkv == null) {
            predefinedAppModifications = new ArrayList<>();
            return;
        }

        String json = mmkv.getString(KEY_DEFAULT_APP_MODIFY, "[]");
        try {
            Type type = new TypeToken<List<CustomApp>>(){}.getType();
            predefinedAppModifications = gson.fromJson(json, type);
            if (predefinedAppModifications == null) {
                predefinedAppModifications = new ArrayList<>();
            }
        } catch (Exception e) {
            Log.e("CustomAppManager", "Error loading predefined app modifications", e);
            predefinedAppModifications = new ArrayList<>();
        }

        // 存量清洗：修复历史脏数据
        if (sanitizeAppListInPlace(predefinedAppModifications, "predefinedAppModifications")) {
            savePredefinedAppModifications();
        }
    }
    
    /**
     * 保存预定义APP的修改记录
     */
    private void savePredefinedAppModifications() {
        if (mmkv == null) {
            Log.w("CustomAppManager", "Cannot save predefined app modifications: MMKV unavailable");
            return;
        }
        
        try {
            String json = gson.toJson(predefinedAppModifications);
            mmkv.putString(KEY_DEFAULT_APP_MODIFY, json).commit();
        } catch (Exception e) {
            Log.e("CustomAppManager", "Error saving predefined app modifications", e);
        }
    }

    /**
     * 从 MMKV 加载首页卡片顺序；若存在已失效或重复包名则就地清洗回写。
     */
    private void loadAppPackageOrder() {
        if (mmkv == null) {
            appPackageOrder = new ArrayList<>();
            return;
        }

        String json = mmkv.getString(KEY_APP_ORDER, "[]");
        List<String> rawOrder = null;
        try {
            Type type = new TypeToken<List<String>>() {}.getType();
            rawOrder = gson.fromJson(json, type);
        } catch (Exception e) {
            Log.e(TAG, "Error loading app package order", e);
        }

        appPackageOrder = normalizePackageOrder(rawOrder, true);
        if (rawOrder != null && !appPackageOrder.equals(rawOrder)) {
            saveAppPackageOrder();
        }
    }

    private List<String> normalizePackageOrder(List<String> rawOrder, boolean requireExisting) {
        List<String> normalized = new ArrayList<>();
        if (rawOrder == null) {
            return normalized;
        }
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        for (String pkg : rawOrder) {
            if (pkg == null) {
                continue;
            }
            String cleaned = sanitizePackageName(pkg);
            if (!isValidPackageName(cleaned)) {
                continue;
            }
            if (requireExisting && !isPackageNameExists(cleaned)) {
                continue;
            }
            if (seen.add(cleaned)) {
                normalized.add(cleaned);
            }
        }
        return normalized;
    }

    private void saveAppPackageOrder() {
        if (mmkv == null) {
            Log.w(TAG, "Cannot save app package order: MMKV unavailable");
            return;
        }

        try {
            String json = gson.toJson(appPackageOrder);
            mmkv.putString(KEY_APP_ORDER, json).commit();
        } catch (Exception e) {
            Log.e(TAG, "Error saving app package order", e);
        }
    }
}
