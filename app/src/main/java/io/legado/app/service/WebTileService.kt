package io.legado.app.service

import android.app.Dialog
import android.app.ForegroundServiceStartNotAllowedException
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.WindowManager.BadTokenException
import androidx.annotation.RequiresApi
import io.legado.app.R
import io.legado.app.constant.IntentAction
import io.legado.app.domain.gateway.OtherSettingsGateway
import io.legado.app.help.LocalNetworkAccess
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.ui.main.MainIntent
import io.legado.app.utils.printOnDebug
import org.koin.android.ext.android.inject


/**
 * web服务快捷开关
 */
@RequiresApi(Build.VERSION_CODES.N)
class WebTileService : TileService() {

    private val otherSettingsGateway by inject<OtherSettingsGateway>()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            when (intent?.action) {
                IntentAction.start -> qsTile?.run {
                    state = Tile.STATE_ACTIVE
                    updateTile()
                }

                IntentAction.stop -> qsTile?.run {
                    state = Tile.STATE_INACTIVE
                    updateTile()
                }
            }
        } catch (e: Exception) {
            e.printOnDebug()
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.run {
            state = if (WebService.isRun) {
                Tile.STATE_ACTIVE
            } else {
                Tile.STATE_INACTIVE
            }
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (WebService.isRun) {
            Coroutine.async {
                otherSettingsGateway.update { it.copy(webServiceAutoStart = false) }
            }
            WebService.stop(this)
        } else if (!LocalNetworkAccess.isGranted(this) || !otherSettingsGateway.currentSettings.webServicePersistent) {
            // TileService 无法发起运行时权限申请，转到宿主 Activity 申请并补启服务
            openInApp()
        } else {
            Coroutine.async {
                otherSettingsGateway.update { it.copy(webServiceAutoStart = true) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val dialog = Dialog(this, R.style.AppTheme_Transparent)
                dialog.setOnShowListener {
                    try {
                        WebService.startForeground(this)
                    } catch (e: ForegroundServiceStartNotAllowedException) {
                        e.printStackTrace()
                    }
                    dialog.dismiss()
                }
                try {
                    showDialog(dialog)
                } catch (e: BadTokenException) {
                    e.printStackTrace()
                }
            } else {
                WebService.start(this)
            }
        }
    }

    private fun openInApp() {
        // A regular service must be started from a visible host.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(MainIntent.createWebServiceLocalNetworkIntent(this))
            return
        }
        startActivityAndCollapse(
            PendingIntent.getActivity(
                this,
                0,
                MainIntent.createWebServiceLocalNetworkIntent(this),
                PendingIntent.FLAG_IMMUTABLE
            )
        )
    }

}