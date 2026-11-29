package com.tubetax.app

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * While TubeTax is an active device admin, Android refuses to uninstall it.
 * It uses no admin policies: it can't lock, wipe, or read anything.
 */
class AdminReceiver : DeviceAdminReceiver() {

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        val p = Prefs(context)
        return "Turning this off costs the uninstall fee (₹${p.uninstallFeeRs}), charged straight away. " +
            "To leave TubeTax, use \"Uninstall TubeTax\" inside the app."
    }

    override fun onDisabled(context: Context, intent: Intent) {
        Protection.check(context)
    }

    companion object {
        fun component(ctx: Context) = ComponentName(ctx, AdminReceiver::class.java)

        fun isActive(ctx: Context) =
            ctx.getSystemService(DevicePolicyManager::class.java).isAdminActive(component(ctx))

        fun remove(ctx: Context) {
            if (isActive(ctx)) ctx.getSystemService(DevicePolicyManager::class.java).removeActiveAdmin(component(ctx))
        }
    }
}
