package com.book.mask.network;

import com.book.mask.config.Share;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class LatestVersionManagerTest {
    private String originalVersion;
    private long originalTimestamp;

    @Before
    public void saveLatestVersionCache() {
        originalVersion = Share.latestVersion;
        originalTimestamp = Share.latestVersionTimestamp;
    }

    @After
    public void restoreLatestVersionCache() {
        Share.latestVersion = originalVersion;
        Share.latestVersionTimestamp = originalTimestamp;
    }

    @Test
    public void freshVersionIsReturned() {
        Share.latestVersion = "2.8.0";
        Share.latestVersionTimestamp = System.currentTimeMillis();

        assertEquals("2.8.0", LatestVersionManager.getFreshLatestVersion());
    }

    @Test
    public void versionOlderThanOneMinuteIsRejected() {
        Share.latestVersion = "2.8.0";
        Share.latestVersionTimestamp = System.currentTimeMillis() - 60_001L;

        assertNull(LatestVersionManager.getFreshLatestVersion());
    }

    @Test
    public void downloadUrlContainsLatestVersion() {
        assertEquals(
                "https://gitee.com/interest2/anti-addiction/releases/download/v2.8.0/app-release.apk",
                LatestVersionManager.buildLatestApkDownloadUrl("2.8.0")
        );
    }

    @Test
    public void shouldShowUpdateBadgeWhenNewVersionNotIgnored() {
        assertTrue(LatestVersionManager.shouldShowUpdateBadge("2.8.0", "2.7.0", ""));
        assertTrue(LatestVersionManager.shouldShowUpdateBadge("2.8.0", "2.7.0", null));
    }

    @Test
    public void shouldSuppressUpdateBadgeForIgnoredOrOlderVersion() {
        assertFalse(LatestVersionManager.shouldShowUpdateBadge("2.8.0", "2.7.0", "2.8.0"));
        assertFalse(LatestVersionManager.shouldShowUpdateBadge("2.8.0", "2.7.0", "2.8"));
        assertFalse(LatestVersionManager.shouldShowUpdateBadge("2.8.0", "2.7.0", "2.9.0"));
    }

    @Test
    public void shouldShowUpdateBadgeAgainWhenNewerVersionArrives() {
        assertTrue(LatestVersionManager.shouldShowUpdateBadge("2.8.1", "2.7.0", "2.8.0"));
        assertTrue(LatestVersionManager.shouldShowUpdateBadge("2.9.0", "2.7.0", "2.8.0"));
    }

    @Test
    public void shouldHideUpdateBadgeWhenNoUpdateOrInvalidVersion() {
        assertFalse(LatestVersionManager.shouldShowUpdateBadge("2.7.0", "2.7.0", ""));
        assertFalse(LatestVersionManager.shouldShowUpdateBadge("2.6.0", "2.7.0", ""));
        assertFalse(LatestVersionManager.shouldShowUpdateBadge("获取失败", "2.7.0", ""));
        assertFalse(LatestVersionManager.shouldShowUpdateBadge("2.8.0", "未成功获取", ""));
    }
}
