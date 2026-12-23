package cn.xjtu.launcher.data

import java.net.URI

internal data class SeatCode(val area: String, val seat: String) {
    companion object {
        fun parse(text: String): SeatCode? {
            if (text.length > 256) return null
            val uri = runCatching { URI(text) }.getOrNull() ?: return null
            if (uri.scheme !in setOf("http", "https") || uri.rawAuthority != "rg.lib.xjtu.edu.cn:8086" ||
                uri.rawPath != "/qavail/" || uri.rawFragment != null) return null
            val parts = uri.rawQuery?.split('&') ?: return null
            if (parts.size != 2) return null
            val values = parts.associate { it.substringBefore('=') to it.substringAfter('=', "") }
            val seat = values["seat"] ?: return null
            val area = values["sp"] ?: return null
            if (!area.matches(Regex("[a-zA-Z0-9_-]{1,64}")) ||
                !seat.matches(Regex("[a-zA-Z0-9_-]{1,32}")) || seat.none { it.isDigit() }) return null
            return SeatCode(area, seat)
        }
    }
}

/** External QR scanner contract. Accept only a validated library seat URI. */
internal class SeatScanner :
    androidx.activity.result.contract.ActivityResultContract<Unit, SeatCode?>() {
    override fun createIntent(context: android.content.Context, input: Unit) =
        android.content.Intent("com.google.zxing.client.android.SCAN")
            .putExtra("SCAN_MODE", "QR_CODE_MODE")
            .putExtra("SAVE_HISTORY", false)

    override fun parseResult(resultCode: Int, intent: android.content.Intent?): SeatCode? {
        if (resultCode != android.app.Activity.RESULT_OK || intent == null) return null
        return runCatching { intent.getStringExtra("SCAN_RESULT")?.let(SeatCode::parse) }.getOrNull()
    }
}
