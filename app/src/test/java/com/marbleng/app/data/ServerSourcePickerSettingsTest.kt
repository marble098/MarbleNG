package com.marbleng.app.data

import android.app.Application
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ServerSourcePickerSettingsTest {
    @Test
    fun dropdownIsTheDefaultAndBothPickerModesPersist() {
        val context = RuntimeEnvironment.getApplication() as Context
        val prefs = context.getSharedPreferences("marbleng-store", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val store = AppStore(context)

        assertEquals("dropdown", store.settings().serversSourcePickerMode)
        store.saveSettings(store.settings().copy(serversSourcePickerMode = "rail"))
        assertEquals("rail", store.settings().serversSourcePickerMode)
        store.saveSettings(store.settings().copy(serversSourcePickerMode = "dropdown"))
        assertEquals("dropdown", store.settings().serversSourcePickerMode)
    }

    @Test
    fun unknownStoredModeSafelyFallsBackToDropdown() {
        val context = RuntimeEnvironment.getApplication() as Context
        val prefs = context.getSharedPreferences("marbleng-store", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("serversSourcePickerMode", "unexpected").commit()
        assertEquals("dropdown", AppStore(context).settings().serversSourcePickerMode)
    }
}
