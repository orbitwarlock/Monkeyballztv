package com.cineo.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppUpdaterTest {
    private val mobile = "monkeyballztv-mobile-v1.0.17.apk"
    private val tv = "monkeyballztv-tv-v1.0.17.apk"

    private fun parse(isTv: Boolean, vararg names: String): AppUpdateInfo? {
        val assets = names.joinToString { """{"name":"$it","browser_download_url":"https://example.com/$it"}""" }
        return AppUpdater.parseReleaseJson(
            body = """{"tag_name":"v1.0.17","assets":[$assets]}""",
            isTv = isTv,
            currentVersion = "1.0.16",
            currentCode = 16L,
            fetchChecksums = false,
        )
    }

    @Test fun selectsTheDevicePackageRegardlessOfOrder() {
        for (assets in listOf(arrayOf(mobile, tv), arrayOf(tv, mobile), arrayOf("android-tv-v1.0.17.apk", mobile, tv))) {
            assertEquals("https://example.com/$tv", parse(true, *assets)?.downloadUrl)
            assertEquals("https://example.com/$mobile", parse(false, *assets)?.downloadUrl)
        }
    }

    @Test fun skipsIncompleteReleasesInsteadOfOfferingTheWrongPackage() {
        assertNull(parse(true, mobile))
        assertNull(parse(false, tv))
        assertNull(parse(true, "monkeyballztv-tv-v1.0.16.apk"))
    }
}
