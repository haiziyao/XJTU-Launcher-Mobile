package cn.xjtu.launcher.platform.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.core.content.pm.PackageInfoCompat
import cn.xjtu.launcher.BuildConfig
import cn.xjtu.launcher.UpdateReceiver
import java.io.File

@Suppress("DEPRECATION")
internal fun verifyArchive(
    context: Context, file: File, hash: String, expected: UpdateRelease? = null
): UpdateRelease {
    require(file.length() in 1..MAX_APK_BYTES)
    if (expected != null) {
        require(file.length() == expected.bytes && hash.equals(expected.sha256, true))
    }
    val pm = context.packageManager
    val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
                else PackageManager.GET_SIGNATURES
    fun PackageInfo.signers() = if (Build.VERSION.SDK_INT >= 28)
        requireNotNull(signingInfo).apkContentsSigners.toSet() else requireNotNull(signatures).toSet()
    val apk = requireNotNull(pm.getPackageArchiveInfo(file.path, flags))
    require(apk.packageName == context.packageName)
    val installed = pm.getPackageInfo(context.packageName, flags)
    val code = PackageInfoCompat.getLongVersionCode(apk)
    val minimum = requireNotNull(apk.applicationInfo).minSdkVersion
    val name = requireNotNull(apk.versionName)
    require(name.isNotBlank() && minimum <= Build.VERSION.SDK_INT)
    require(code > PackageInfoCompat.getLongVersionCode(installed) && code <= Int.MAX_VALUE)
    require(apk.signers().isNotEmpty() && apk.signers() == installed.signers())
    if (expected != null) {
        require(code == expected.code.toLong() && name == expected.name && minimum == expected.minSdk)
        return expected
    }
    return UpdateRelease(code.toInt(), name, "本地安装包 · 已核对包名和签名", null,
        file.length(), hash, minimum)
}

internal val Context.updates get() = getSharedPreferences("updates", Context.MODE_PRIVATE)
internal const val INSTALL_SESSION = "installSession"
internal const val INSTALL_NOTICE = "installNotice"
internal enum class InstallNotice(val message: String) {
    Cancelled("已取消安装，需要时可以重新检查。"),
    Failed("未能安装，请重新检查更新。")
}

internal fun notifyUpdated(context: Context) {
    val target = context.updates.getInt("target", 0)
    if (target > 0 && target == BuildConfig.VERSION_CODE) {
        context.updates.edit().remove("target").remove(INSTALL_SESSION).remove(INSTALL_NOTICE).apply()
        Toast.makeText(context, "已更新至 ${BuildConfig.VERSION_NAME}", Toast.LENGTH_LONG).show()
    }
}

internal fun installUpdate(context: Context, file: File, release: UpdateRelease) {
    val installer = context.packageManager.packageInstaller
    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
    params.setAppPackageName(context.packageName)
    val id = installer.createSession(params)
    try {
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, release.bytes).use { sink ->
                val hash = file.inputStream().use { transfer(it, sink, release.bytes) {} }
                require(file.length() == release.bytes && hash.equals(release.sha256, true))
                session.fsync(sink)
            }
            // PackageInstaller supplies the status extras, including the confirmation Intent.
            val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val callback = PendingIntent.getBroadcast(
                context, id, Intent(context, UpdateReceiver::class.java)
                    .putExtra(PackageInstaller.EXTRA_SESSION_ID, id), mutable
            )
            check(context.updates.edit().putInt("target", release.code).putInt(INSTALL_SESSION, id)
                .remove(INSTALL_NOTICE).commit())
            session.commit(callback.intentSender)
        }
    } catch (e: Exception) {
        if (context.updates.getInt(INSTALL_SESSION, -1) == id) {
            context.updates.edit().remove("target").remove(INSTALL_SESSION).apply()
        }
        runCatching { installer.abandonSession(id) }
        throw e
    }
}
