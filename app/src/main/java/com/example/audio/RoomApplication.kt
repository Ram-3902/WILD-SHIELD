package com.example.audio

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.audio.Model.Room.NoteDatabase
import com.zegocloud.uikit.prebuilt.call.ZegoUIKitPrebuiltCallService
import com.zegocloud.uikit.prebuilt.call.config.ZegoMenuBarButtonName
import com.zegocloud.uikit.prebuilt.call.event.CallEndListener
import com.zegocloud.uikit.prebuilt.call.event.ErrorEventsListener
import com.zegocloud.uikit.prebuilt.call.invite.ZegoUIKitPrebuiltCallInvitationConfig
import com.zegocloud.uikit.prebuilt.call.invite.internal.ZegoUIKitPrebuiltCallConfigProvider

class RoomApplication : Application() {
    companion object {
        private const val ALERT_CHANNEL_ID = "wild_shield_call_alerts"
        private const val ALERT_NOTIFICATION_ID = 4001
    }

    val database: NoteDatabase by lazy { NoteDatabase.Companion.getDatabase(this) }

    var webSocketClient: AudioWebSocketClient? = null
    var onMessageCallback: ((String) -> Unit)? = null
    private var initializedUserId: String? = null

    override fun onCreate() {
        super.onCreate()
        createAlertNotificationChannel()
    }

    private fun createAlertNotificationChannel() {
        val channel = NotificationChannel(
            ALERT_CHANNEL_ID,
            "Wild Shield Call Risk Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Real-time scam call risk alerts during active voice calls"
            enableVibration(true)
        }
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun getVibrator(): Vibrator {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            manager.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
    }

    private fun handleIncomingRisk(riskLabel: String) {
        onMessageCallback?.invoke(riskLabel)

        val normalized = riskLabel.trim().uppercase()
        val isHighRisk = "SCAM ALERT" in normalized ||
            "HIGH RISK" in normalized ||
            normalized == "SCAM"
        val isModerate = "MODERATE" in normalized

        if (isHighRisk) {
            val pattern = longArrayOf(0, 600, 300)
            val amplitudes = intArrayOf(0, 255, 0)
            getVibrator().vibrate(VibrationEffect.createWaveform(pattern, amplitudes, 0))
        } else {
            getVibrator().cancel()
        }

        if (normalized == "DISCONNECTED") {
            NotificationManagerCompat.from(this).cancel(ALERT_NOTIFICATION_ID)
            return
        }

        if (isHighRisk || isModerate || "LOW RISK" in normalized || "SAFE" in normalized) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val title = if (isHighRisk) "⚠️ Wild Shield Scam Warning" else "Wild Shield Call Status"
            val priority = if (isHighRisk) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH
            val notification = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_call)
                .setContentTitle(title)
                .setContentText(riskLabel)
                .setPriority(priority)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setOngoing(true)
                .setOnlyAlertOnce(!isHighRisk)
                .build()
            NotificationManagerCompat.from(this).notify(ALERT_NOTIFICATION_ID, notification)
        }
    }

    // 🚀 NEW FUNCTION: We call this from the UI once we have the user's details!
    fun initZegoCalling(currentUserID: String, currentUserName: String) {
        if (currentUserID.isBlank() || initializedUserId == currentUserID) return
        if (initializedUserId != null) {
            disconnectZego()
        }

        val appID = 1397594403L
        val appSign = "3cb34d35b93661ecf2ed1eecdff06099ff2c138265ff0e88da80556ef34166b0"

        val callInvitationConfig = ZegoUIKitPrebuiltCallInvitationConfig().apply {
            provider = ZegoUIKitPrebuiltCallConfigProvider { invitationData ->
                val config = ZegoUIKitPrebuiltCallInvitationConfig.generateDefaultConfig(invitationData)

                config.topMenuBarConfig.isVisible = true
                config.topMenuBarConfig.buttons.add(ZegoMenuBarButtonName.MINIMIZING_BUTTON)

                if (invitationData.inviter?.userID != currentUserID) {
                    webSocketClient?.disconnect()
                    webSocketClient = AudioWebSocketClient(BuildConfig.WS_URL) { text ->
                        handleIncomingRisk(text)
                    }
                    webSocketClient?.connect()
                    startAudioIntercept(webSocketClient!!)
                } else {
                    onMessageCallback?.invoke("CALLING")
                }
                config
            }
        }

        ZegoUIKitPrebuiltCallService.events.errorEventsListener =
            ErrorEventsListener { errorCode, message -> Log.e("Srijan", "⚠️ ZEGO ERROR: $message") }

        ZegoUIKitPrebuiltCallService.events.callEvents.callEndListener =
            CallEndListener { _, _ ->
                stopAudioIntercept()
                webSocketClient?.disconnect()
                webSocketClient = null
                handleIncomingRisk("DISCONNECTED")
            }

        // Initialize Zego with the dynamic data!
        ZegoUIKitPrebuiltCallService.init(this, appID, appSign, currentUserID, currentUserName, callInvitationConfig)
        initializedUserId = currentUserID
        Log.d("Srijan", "Zego Initialized for User: $currentUserName ($currentUserID)")
    }

    fun disconnectZego() {
        stopAudioIntercept()
        webSocketClient?.disconnect()
        webSocketClient = null
        getVibrator().cancel()
        NotificationManagerCompat.from(this).cancel(ALERT_NOTIFICATION_ID)
        try {
            ZegoUIKitPrebuiltCallService.unInit()
        } catch (e: Exception) {
            Log.w("Srijan", "Zego unInit skipped: ${e.message}")
        }
        initializedUserId = null
        Log.d("Srijan", "Zego Offline: User fully disconnected.")
    }
}