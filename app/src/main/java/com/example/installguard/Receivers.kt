package com.example.installguard

import android.app.admin.DeviceAdminReceiver
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AdminReceiver : DeviceAdminReceiver()

/** After a reboot, always go back to the blocked state. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Policy.isOwner(context)) {
            Policy.block(context)
            ActivityLog.schedule(context)
        }
    }
}

/** Fires when a temporary unblock runs out. */
class ReblockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Policy.isOwner(context)) Policy.block(context)
    }
}
