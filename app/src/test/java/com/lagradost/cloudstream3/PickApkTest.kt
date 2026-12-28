package com.lagradost.cloudstream3

import com.lagradost.cloudstream3.ui.settings.GithubReleases.pickApk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PickApkTest {
    private val names = listOf("yozora-1.0.0-arm64-v8a.apk", "yozora-1.0.0-armeabi-v7a.apk", "yozora-1.0.0.apk")

    @Test
    fun picksTheFileOfThePhone() {
        assertEquals(0, pickApk(names, listOf("arm64-v8a", "armeabi-v7a")))
        assertEquals(1, pickApk(names, listOf("armeabi-v7a")))
        assertEquals(2, pickApk(names, listOf("x86_64", "x86")))
    }

    @Test
    fun neverPicksAFileForAnotherPhone() {
        assertNull(pickApk(names.take(2), listOf("x86")))
        assertNull(pickApk(emptyList(), listOf("arm64-v8a")))
    }
}
