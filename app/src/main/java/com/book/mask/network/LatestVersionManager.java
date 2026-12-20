package com.book.mask.network;

import com.book.mask.config.Share;

import java.util.regex.Pattern;

public final class LatestVersionManager {
    private static final Object VERSION_REQUEST_LOCK = new Object();
    private static final long LATEST_VERSION_VALIDITY_MS = 60_000L;
    private static final Pattern SAFE_VERSION_PATTERN = Pattern.compile("^\\d+(\\.\\d+){1,3}$");
    private static final String APK_DOWNLOAD_URL_PREFIX =
            "https://gitee.com/interest2/anti-addiction/releases/download/v";
    private static final String APK_DOWNLOAD_URL_SUFFIX = "/app-release.apk";

    private LatestVersionManager() {
    }

    public static boolean isValidVersion(String version) {
        return version != null && SAFE_VERSION_PATTERN.matcher(version.trim()).matches();
    }

    /**
     * 判断远端版本是否高于本地版本。
     */
    public static boolean hasUpdate(String remoteVersion, String localVersion) {
        if (!isValidVersion(remoteVersion) || localVersion == null) {
            return false;
        }
        return compareVersion(remoteVersion, localVersion) > 0;
    }

    /**
     * 判断是否应显示版本更新红点：远端有新版本，且未被用户忽略该版本（或更高版本）。
     */
    public static boolean shouldShowUpdateBadge(
            String remoteVersion, String localVersion, String ignoredVersion) {
        if (!hasUpdate(remoteVersion, localVersion)) {
            return false;
        }
        if (isValidVersion(ignoredVersion) && compareVersion(ignoredVersion, remoteVersion) >= 0) {
            return false;
        }
        return true;
    }

    /**
     * 比较两个形如 "2.8.0" 的版本号。
     * 返回正数表示 left 更新（更大），0 表示相等，负数表示 left 更旧。
     * 任一版本无法解析为数字段时，返回 0。
     */
    public static int compareVersion(String left, String right) {
        String[] leftParts = left.trim().split("\\.");
        String[] rightParts = right.trim().split("\\.");
        int length = Math.max(leftParts.length, rightParts.length);
        for (int i = 0; i < length; i++) {
            Integer leftPart = parseVersionPart(leftParts, i);
            Integer rightPart = parseVersionPart(rightParts, i);
            if (leftPart == null || rightPart == null) {
                return 0;
            }
            if (!leftPart.equals(rightPart)) {
                return leftPart > rightPart ? 1 : -1;
            }
        }
        return 0;
    }

    private static Integer parseVersionPart(String[] parts, int index) {
        if (index >= parts.length) {
            return 0;
        }
        try {
            return Integer.parseInt(parts[index].trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static String refreshLatestVersion() {
        synchronized (VERSION_REQUEST_LOCK) {
            return requestLatestVersion();
        }
    }

    public static String getLatestVersionForDownload() {
        synchronized (VERSION_REQUEST_LOCK) {
            String freshVersion = getFreshLatestVersion();
            return freshVersion != null ? freshVersion : requestLatestVersion();
        }
    }

    private static String requestLatestVersion() {
        AppConfigManager.refreshConfig();
        return getFreshLatestVersion();
    }

    public static String getFreshLatestVersion() {
        String version = Share.latestVersion;
        long timestamp = Share.latestVersionTimestamp;
        long now = System.currentTimeMillis();
        boolean isFresh = isValidVersion(version)
                && timestamp > 0L
                && now >= timestamp
                && now - timestamp <= LATEST_VERSION_VALIDITY_MS;
        return isFresh ? version : null;
    }

    public static String buildLatestApkDownloadUrl(String version) {
        if (!isValidVersion(version)) {
            throw new IllegalArgumentException("Invalid version format: " + version);
        }
        return APK_DOWNLOAD_URL_PREFIX + version.trim() + APK_DOWNLOAD_URL_SUFFIX;
    }
}
