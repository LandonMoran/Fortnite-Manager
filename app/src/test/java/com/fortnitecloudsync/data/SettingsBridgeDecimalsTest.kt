package com.fortnitecloudsync.data

import com.fortnitecloudsync.data.bridge.SettingsBridge
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Float look and turn speed rows carry decimal places for the phone number field. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsBridgeDecimalsTest {

    private val whole = File("../kotlin-core/settings-core/src/test/resources/fixtures/whole/input.sav")

    @Test
    fun float_look_rows_have_four_decimals_and_uint_rows_have_none() {
        SettingsBridge.configure(File("src/main/assets/settings-data"))
        val json = JSONObject(SettingsBridge.openSettings(whole.readBytes()))
        assertTrue("the fixture did not open: ${json.optString("error")}", json.optBoolean("ok"))
        val rows = HashMap<String, JSONObject>()
        val tabs = json.getJSONArray("tabs")
        for (t in 0 until tabs.length()) {
            val tab = tabs.getJSONObject(t)
            val groups = tab.getJSONArray("groups")
            for (g in 0 until groups.length()) {
                val settings = groups.getJSONObject(g).getJSONArray("settings")
                for (s in 0 until settings.length()) {
                    val row = settings.getJSONObject(s)
                    rows[row.getString("id")] = row
                }
            }
        }
        val floatRow = rows["look/Basic.LookBuildModeMultiplier"]
        assertTrue("the float look row is missing", floatRow != null)
        assertEquals(4, floatRow!!.optInt("decimals", -1))

        val uintRow = rows["look/Advanced.LookHorizontalSpeed"]
        assertTrue("the uint look row is missing", uintRow != null)
        assertEquals(0, uintRow!!.optInt("decimals", -1))

        val speedRow = rows["turn/speed:Turn"]
        assertTrue("the turn speed row is missing", speedRow != null)
        assertEquals(1, speedRow!!.optInt("decimals", -1))
    }
}
