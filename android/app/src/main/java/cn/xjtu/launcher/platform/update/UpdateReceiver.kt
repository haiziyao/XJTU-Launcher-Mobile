package cn.xjtu.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.widget.Toast
import cn.xjtu.launcher.platform.update.INSTALL_NOTICE
import cn.xjtu.launcher.platform.update.INSTALL_SESSION
import cn.xjtu.launcher.platform.update.InstallNotice
import cn.xjtu.launcher.platform.update.updates

class UpdateReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = context.updates
        // A delayed cancellation must not invalidate a newer package installation.
        val active = prefs.getInt(INSTALL_SESSION, -1)
        if (!prefs.contains("target") || active != intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_SUCCESS) return
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            if (confirm != null && runCatching {
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.isSuccess) return
        }
        val notice = if (status == PackageInstaller.STATUS_FAILURE_ABORTED) InstallNotice.Cancelled else InstallNotice.Failed
        // Store only the local category. The installer can return after the screen is recreated.
        prefs.edit().remove("target").remove(INSTALL_SESSION).putString(INSTALL_NOTICE, notice.name).apply()
        Toast.makeText(context, notice.message, Toast.LENGTH_LONG).show()
    }
}
