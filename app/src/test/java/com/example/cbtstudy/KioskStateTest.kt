package com.example.cbtstudy

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KioskStateTest {

    @Test
    fun testKioskStateToggle() {
        KioskState.allowRestart = true
        assertTrue(KioskState.allowRestart)
        
        KioskState.allowRestart = false
        assertFalse(KioskState.allowRestart)
        
        KioskState.allowRestart = true
        assertTrue(KioskState.allowRestart)
    }
}
