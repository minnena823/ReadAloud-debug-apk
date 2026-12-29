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
    fun lockMode(ctx: Context): Boolean =
        ctx.getSharedPreferences("settings_hub", Context.MODE_PRIVATE).getBoolean("lock_mode", false)

    fun setLockMode(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences("settings_hub", Context.MODE_PRIVATE).edit().putBoolean("lock_mode", on).apply()
    }

    fun show(act: AppCompatActivity, onChanged: () -> Unit) {
        val lock = lockMode(act)
        val items = arrayOf(
            "阅读设置", "朗读设置", "消息通知设置", "锁屏模式:" + (if (lock) "已开启" else "已关闭"), "隐私设置", "清除缓存"
        )
        AlertDialog.Builder(act).setTitle("设置").setItems(items) { _, w ->
            when (w) {
                0 -> SettingsUi.show(act, { onChanged() }, null)
                1 -> SettingsUi.listen(act)
                2 -> openNotificationSettings(act)
                3 -> toggleLock(act, onChanged)
                4 -> openAppDetails(act)
                else -> clearCache(act)
            }
        }.setNegativeButton("关闭", null).show()
    }

    fun voiceMenu(act: AppCompatActivity) {
        AlertDialog.Builder(act).setTitle("朗读声音").setItems(arrayOf("语音库", "朗读设置")) { _, w ->
            if (w == 0) act.startActivity(Intent(act, VoiceActivity::class.java)) else SettingsUi.listen(act)
        }.setNegativeButton("关闭", null).show()
    }

    private fun openNotificationSettings(act: AppCompatActivity) {
        try {
            act.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, act.packageName)
            )
        } catch (e: Exception) {
            openAppDetails(act)
        }
    }

    private fun openAppDetails(act: AppCompatActivity) {
        try {
            act.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + act.packageName)))
        } catch (e: Exception) {
            Toast.makeText(act, "无法打开系统设置", Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleLock(act: AppCompatActivity, onChanged: () -> Unit) {
        val now = lockMode(act)
        if (!now && !Settings.canDrawOverlays(act)) {
            AlertDialog.Builder(act).setTitle("需要悬浮窗权限")
                .setMessage("锁屏模式要在关屏后弹出控制页,需要「显示在其他应用上层」权限。")
                .setPositiveButton("去开启") { _, _ ->
                    try {
                        act.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + act.packageName)))
                    } catch (e: Exception) {
                    }
                }
                .setNegativeButton("取消", null).show()
            return
        }
        setLockMode(act, !now)
        Toast.makeText(act, if (!now) "锁屏模式已开启:朗读时关屏,锁屏上会出现播放控制页" else "锁屏模式已关闭", Toast.LENGTH_LONG).show()
        show(act, onChanged)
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

    private fun clearCache(act: AppCompatActivity) {
        var total = size(act.cacheDir) + size(act.externalCacheDir)
        for (p in partFiles(act)) total += size(p)
        val mb = String.format(Locale.US, "%.1f", total / 1048576.0)
        AlertDialog.Builder(act).setTitle("清除缓存")
            .setMessage("将清除约 $mb MB 的临时文件(分享图、未完成的音库下载等)。\n书、书签、已下载的音库不会被删除。")
            .setPositiveButton("清除") { _, _ ->
                act.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                act.externalCacheDir?.listFiles()?.forEach { it.deleteRecursively() }
                if (Voices.busyId == null) for (p in partFiles(act)) p.deleteRecursively()
                Toast.makeText(act, "已清除缓存", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null).show()
    }
}
