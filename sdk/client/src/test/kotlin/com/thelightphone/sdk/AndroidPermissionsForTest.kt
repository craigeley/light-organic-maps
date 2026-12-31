package com.thelightphone.sdk

import android.Manifest
import kotlin.test.Test
import kotlin.test.assertEquals

class AndroidPermissionsForTest {
    @Test
    fun `fine location is requested together with coarse location`() {
        assertEquals(
            listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            androidPermissionsFor(Manifest.permission.ACCESS_FINE_LOCATION),
        )
    }

    @Test
    fun `other permissions are requested on their own`() {
        assertEquals(listOf(Manifest.permission.CAMERA), androidPermissionsFor(Manifest.permission.CAMERA))
    }
}
