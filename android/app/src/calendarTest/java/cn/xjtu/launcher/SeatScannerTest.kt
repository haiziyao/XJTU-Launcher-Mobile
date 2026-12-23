package cn.xjtu.launcher

import android.app.Activity
import android.content.Intent
import cn.xjtu.launcher.data.SeatCode
import cn.xjtu.launcher.data.SeatScanner
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SeatScannerTest {
    @Test fun requestsTextWithoutSendingAnySessionData() {
        val scan = SeatScanner()
        val request = scan.createIntent(RuntimeEnvironment.getApplication(), Unit)
        assertEquals("com.google.zxing.client.android.SCAN", request.action)
        assertEquals("QR_CODE_MODE", request.getStringExtra("SCAN_MODE"))
        assertNull(request.data)
        assertEquals(setOf("SCAN_MODE", "SAVE_HISTORY"), request.extras!!.keySet())
        val response = Intent().putExtra("SCAN_RESULT", "http://rg.lib.xjtu.edu.cn:8086/qavail/?sp=west&seat=007")
        assertNull(scan.parseResult(Activity.RESULT_CANCELED, response))
        assertNull(scan.parseResult(Activity.RESULT_OK, null))
        assertEquals(SeatCode("west", "007"), scan.parseResult(Activity.RESULT_OK, response))
        assertNull(scan.parseResult(Activity.RESULT_OK, Intent().putExtra("SCAN_RESULT", "https://example.org")))
    }
}
