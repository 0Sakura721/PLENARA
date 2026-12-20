package com.plenara.app

import org.json.JSONObject
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ImportValidationTest {
    @Test
    fun foreignJsonRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            validatePlenaraExport(JSONObject("{}"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            validatePlenaraExport(
                JSONObject("""{"app":"OTHER","sessions":[],"messages":[]}"""),
            )
        }
    }

    @Test
    fun incompleteExportRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            validatePlenaraExport(JSONObject("""{"app":"PLENARA"}"""))
        }
    }

    @Test
    fun realExportAccepted() {
        validatePlenaraExport(
            JSONObject("""{"app":"PLENARA","sessions":[],"messages":[]}"""),
        )
    }
}
