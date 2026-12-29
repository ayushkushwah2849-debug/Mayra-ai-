package com.ayush.mayra

import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

data class Msg(val app: String, val from: String, val text: String, val reply: Notification.Action?)

class Inbox : NotificationListenerService() {
    companion object {
        val messages = mutableListOf<Msg>()
        private val apps = mapOf("com.whatsapp" to "WhatsApp", "com.google.android.gm" to "Gmail",
            "com.google.android.apps.messaging" to "SMS")

        fun reply(context: Context, from: String, text: String): Boolean {
            val action = messages.lastOrNull { it.reply != null && it.from.equals(from, true) }?.reply ?: return false
            val inputs = action.remoteInputs ?: return false
            val data = Bundle().apply { inputs.forEach { putCharSequence(it.resultKey, text) } }
            val intent = Intent()
            RemoteInput.addResultsToIntent(inputs, intent, data)
            return runCatching { action.actionIntent.send(context, 0, intent) }.isSuccess
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val app = apps[sbn.packageName] ?: return
        val extras = sbn.notification.extras
        val from = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return
        val reply = sbn.notification.actions?.firstOrNull { !it.remoteInputs.isNullOrEmpty() }
        messages.add(Msg(app, from, text, reply))
        if (messages.size > 15) messages.removeAt(0)
    }
}
