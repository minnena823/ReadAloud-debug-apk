package com.nena.readaloud

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.util.Locale

object SettingsHub {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("settings_hub", Context.MODE_PRIVATE)

    fun lockMode(ctx: Context): Boolean = sp(ctx).getBoolean("lock_mode", false)
    fun setLockMode(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("lock_mode", on).apply()
    fun notifAuthor(ctx: Context): Boolean = sp(ctx).getBoolean("notif_author", true)
    fun setNotifAuthor(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("notif_author", on).apply()
    fun statusIcon(ctx: Context): Boolean = sp(ctx).getBoolean("status_icon", true)
    fun setStatusIcon(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("status_icon", on).apply()
    fun notifBar(ctx: Context): Boolean = sp(ctx).getBoolean("notif_bar", true)
    fun setNotifBar(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("notif_bar", on).apply()
    fun textStyles(ctx: Context): Boolean = sp(ctx).getBoolean("text_styles", true)
    fun setTextStyles(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("text_styles", on).apply()
    fun eink(ctx: Context): Boolean = sp(ctx).getBoolean("eink", false)
    fun setEink(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("eink", on).apply()
    fun lockSpin(ctx: Context): Boolean = sp(ctx).getBoolean("lock_spin", true)
    fun setLockSpin(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("lock_spin", on).apply()
    fun lockShape(ctx: Context): Int = sp(ctx).getInt("lock_shape", 0)
    fun setLockShape(ctx: Context, v: Int) = sp(ctx).edit().putInt("lock_shape", v).apply()
    fun lockCover(ctx: Context): Boolean = sp(ctx).getBoolean("lock_cover", true)
    fun setLockCover(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("lock_cover", on).apply()

    fun openNotificationSettings(act: AppCompatActivity) {
        try {
            act.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, act.packageName)
            )
        } catch (e: Exception) {
            openAppDetails(act)
        }
    }

    fun openAppDetails(act: AppCompatActivity) {
        try {
            act.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + act.packageName)))
        } catch (e: Exception) {
            Toast.makeText(act, "无法打开系统设置", Toast.LENGTH_SHORT).show()
        }
    }

    private fun size(f: File?): Long {
        if (f == null || !f.exists()) return 0L
        if (f.isFile) return f.length()
        var n = 0L
        f.listFiles()?.forEach { n += size(it) }
        return n
    }

    private fun partFiles(ctx: Context): List<File> =
        File(ctx.filesDir, "voices").listFiles { x -> x.name.endsWith(".part") }?.toList() ?: emptyList()

    fun clearCache(act: AppCompatActivity) {
        var total = size(act.cacheDir) + size(act.externalCacheDir)
        for (p in partFiles(act)) total += size(p)
        val mb = String.format(Locale.US, "%.1f", total / 1048576.0)
        AlertDialog.Builder(act).setTitle("清除缓存")
            .setMessage("将清除约 $mb MB 的临时文件(分享图、未完成的音库下载等)。\n书、书签、已下载的音库不会被删除。")
            .setPositiveButton("清除") { _, _ ->
                act.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                act.externalCacheDir?.listFiles()?.forEach { it.deleteRecursively() }
                if (Voices.busyId.isEmpty()) for (p in partFiles(act)) p.deleteRecursively()
                Toast.makeText(act, "已清除缓存", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null).show()
    }
}
