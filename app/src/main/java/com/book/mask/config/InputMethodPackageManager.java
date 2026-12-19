package com.book.mask.config;

import android.content.Context;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.tencent.mmkv.MMKV;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;

/**
 * Stores user-detected input method packages so keyboard windows are not treated as target apps.
 */
public class InputMethodPackageManager {
    private static final String TAG = "InputMethodPackageMgr";
    private static final String PREF_NAME = "input_method_packages";
    private static final String KEY_PACKAGES = "packages";

    private static volatile InputMethodPackageManager instance;

    private final Gson gson = new Gson();
    private MMKV mmkv;
    private List<String> packages = new ArrayList<>();

    private InputMethodPackageManager() {
        try {
            mmkv = MMKV.mmkvWithID(PREF_NAME);
        } catch (Exception e) {
            Log.w(TAG, "MMKV init failed", e);
            mmkv = null;
        }
        load();
    }

    public static InputMethodPackageManager getInstance() {
        if (instance == null) {
            synchronized (InputMethodPackageManager.class) {
                if (instance == null) {
                    instance = new InputMethodPackageManager();
                }
            }
        }
        return instance;
    }

    public synchronized boolean addPackage(String packageName) {
        String normalizedPackageName = normalize(packageName);
        if (normalizedPackageName.isEmpty() || packages.contains(normalizedPackageName)) {
            return false;
        }

        packages.add(normalizedPackageName);
        save();
        return true;
    }

    public void registerEnabledInputMethods(Context context) {
        if (context == null) {
            return;
        }
        try {
            InputMethodManager imm =
                    (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                List<InputMethodInfo> enabledList = imm.getEnabledInputMethodList();
                if (enabledList != null) {
                    boolean addedAny = false;
                    synchronized (this) {
                        for (InputMethodInfo info : enabledList) {
                            if (info == null) {
                                continue;
                            }
                            String pkg = normalize(info.getPackageName());
                            if (!pkg.isEmpty() && !packages.contains(pkg)) {
                                packages.add(pkg);
                                addedAny = true;
                            }
                        }
                        if (addedAny) {
                            save();
                        }
                    }
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Failed to register enabled input methods", e);
        }
        registerDefaultInputMethod(context);
    }

    public void registerDefaultInputMethod(Context context) {
        if (context == null) {
            return;
        }

        try {
            String inputMethodId = Settings.Secure.getString(
                    context.getContentResolver(),
                    Settings.Secure.DEFAULT_INPUT_METHOD
            );
            String packageName = extractPackageName(inputMethodId);
            if (packageName.isEmpty()) {
                Log.w(TAG, "No default input method package detected");
                return;
            }

            boolean added = addPackage(packageName);
            Log.d(TAG, added
                    ? "Registered default input method: " + packageName
                    : "Default input method already registered: " + packageName);
        } catch (RuntimeException e) {
            Log.w(TAG, "Failed to register default input method", e);
        }
    }

    public synchronized boolean contains(String packageName) {
        String normalizedPackageName = normalize(packageName);
        if (normalizedPackageName.isEmpty()) {
            return false;
        }
        return packages.contains(normalizedPackageName);
    }

    private void load() {
        if (mmkv == null) {
            return;
        }

        String json = mmkv.getString(KEY_PACKAGES, "[]");
        try {
            Type type = new TypeToken<List<String>>() {}.getType();
            List<String> loadedPackages = gson.fromJson(json, type);
            if (loadedPackages != null) {
                packages = new ArrayList<>();
                for (String packageName : loadedPackages) {
                    String normalizedPackageName = normalize(packageName);
                    if (!normalizedPackageName.isEmpty() && !packages.contains(normalizedPackageName)) {
                        packages.add(normalizedPackageName);
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "load failed", e);
        }
    }

    private void save() {
        if (mmkv == null) {
            return;
        }

        try {
            mmkv.putString(KEY_PACKAGES, gson.toJson(packages)).commit();
        } catch (Exception e) {
            Log.w(TAG, "save failed", e);
        }
    }

    private String normalize(String packageName) {
        if (TextUtils.isEmpty(packageName)) {
            return "";
        }
        return packageName.trim();
    }

    private String extractPackageName(String inputMethodId) {
        String normalizedInputMethodId = normalize(inputMethodId);
        int separatorIndex = normalizedInputMethodId.indexOf('/');
        if (separatorIndex <= 0) {
            return normalizedInputMethodId;
        }
        return normalizedInputMethodId.substring(0, separatorIndex).trim();
    }
}
