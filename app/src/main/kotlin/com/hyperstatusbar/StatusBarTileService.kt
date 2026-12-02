package com.hyperstatusbar

import android.content.Context
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.hyperstatusbar.core.Prefs
import io.github.libxposed.service.XposedService

/**
 * 「启用状态栏管控」的快捷开关磁贴。
 *
 * 写入逻辑与设置页保持一致：先落本地（UI 侧的权威副本），再推远端
 * （SystemUI 进程内的 Hook 只读远端）。远端 binder 是异步送达的，
 * 首次点击磁贴时可能还没连上，因此注册一个一次性监听，等服务就绪后补齐，
 * 避免出现「磁贴显示开了、Hook 却没读到」的割裂。
 */
class StatusBarTileService : TileService() {

    private var pendingRemoteListener: PrivacyDotApp.ServiceStateListener? = null

    private fun localPrefs(): android.content.SharedPreferences =
        getSharedPreferences(Prefs.LOCAL_GROUP, Context.MODE_PRIVATE)

    private fun currentEnabled(): Boolean =
        localPrefs().getBoolean(Prefs.Keys.SB_ENABLE, false)

    private fun writeRemote(enabled: Boolean) {
        val service = PrivacyDotApp.service ?: return
        Prefs.remotePreferencesForUi(service)
            ?.edit()
            ?.putBoolean(Prefs.Keys.SB_ENABLE, enabled)
            ?.apply()
    }

    private fun syncRemoteWhenReady(enabled: Boolean) {
        val listener = object : PrivacyDotApp.ServiceStateListener {
            override fun onServiceStateChanged(service: XposedService?) {
                if (service == null) return
                Prefs.remotePreferencesForUi(service)
                    ?.edit()
                    ?.putBoolean(Prefs.Keys.SB_ENABLE, enabled)
                    ?.apply()
                PrivacyDotApp.removeServiceListener(this)
                pendingRemoteListener = null
            }
        }
        pendingRemoteListener = listener
        PrivacyDotApp.addServiceListener(listener)
    }

    override fun onStartListening() {
        updateTile(currentEnabled())
    }

    override fun onClick() {
        val next = !currentEnabled()
        localPrefs().edit().putBoolean(Prefs.Keys.SB_ENABLE, next).apply()
        writeRemote(next)
        if (PrivacyDotApp.service == null) {
            syncRemoteWhenReady(next)
        }
        updateTile(next)
    }

    private fun updateTile(enabled: Boolean) {
        qsTile?.apply {
            state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = getString(R.string.sb_tile_label)
            updateTile()
        }
    }

    override fun onDestroy() {
        pendingRemoteListener?.let { PrivacyDotApp.removeServiceListener(it) }
        pendingRemoteListener = null
        super.onDestroy()
    }
}
