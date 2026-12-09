package com.example.installguard

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import org.json.JSONArray
import android.os.UserManager
import java.security.MessageDigest
import java.security.SecureRandom

object Policy {
    private const val PREFS = "guard"
    private val RESTRICTIONS = listOf(
        UserManager.DISALLOW_INSTALL_APPS,
        UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES
    )

    private fun dpm(c: Context) = c.getSystemService(DevicePolicyManager::class.java)
    private fun admin(c: Context) = ComponentName(c, AdminReceiver::class.java)
    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isOwner(c: Context) = dpm(c).isDeviceOwnerApp(c.packageName)

    fun isBlocked(c: Context): Boolean =
        dpm(c).getUserRestrictions(admin(c)).getBoolean(UserManager.DISALLOW_INSTALL_APPS)

    /** Block all installs and stop this app from being uninstalled. */
    fun block(c: Context) {
        val d = dpm(c); val a = admin(c)
        RESTRICTIONS.forEach { d.addUserRestriction(a, it) }
        d.setUninstallBlocked(a, c.packageName, true)
        runCatching { applyAppBlocks(c) }
        runCatching { applySiteBlocks(c) }
        cancelAlarm(c)
        prefs(c).edit().putLong("unblockUntil", 0).apply()
    }

    /** Allow installs for a limited time, then block again automatically. */
    fun unblock(c: Context, minutes: Int) {
        val d = dpm(c); val a = admin(c)
        RESTRICTIONS.forEach { d.clearUserRestriction(a, it) }
        val until = System.currentTimeMillis() + minutes * 60_000L
        prefs(c).edit().putLong("unblockUntil", until).apply()
        val am = c.getSystemService(AlarmManager::class.java)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until, alarmIntent(c))
    }

    /** Called when the app opens, in case the alarm was missed. */
    fun reblockIfExpired(c: Context) {
        val until = prefs(c).getLong("unblockUntil", 0)
        if (until != 0L && System.currentTimeMillis() >= until) block(c)
    }

    fun unblockUntil(c: Context) = prefs(c).getLong("unblockUntil", 0)

    /** Remove all protection and give up device-owner status. */
    fun removeProtection(c: Context) {
        val d = dpm(c); val a = admin(c)
        RESTRICTIONS.forEach { d.clearUserRestriction(a, it) }
        d.setUninstallBlocked(a, c.packageName, false)
        clearBlocks(c)
        cancelAlarm(c)
        d.clearDeviceOwnerApp(c.packageName)
    }

    private fun alarmIntent(c: Context) = PendingIntent.getBroadcast(
        c, 0, Intent(c, ReblockReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun cancelAlarm(c: Context) =
        c.getSystemService(AlarmManager::class.java).cancel(alarmIntent(c))

    // ---- App and website blocking ----

    private val NEVER_SUSPEND = setOf(
        "com.android.settings", "com.android.phone", "com.android.dialer",
        "com.google.android.dialer", "com.android.systemui"
    )

    fun blockedPackages(c: Context): Set<String> =
        prefs(c).getStringSet("blockedPkgs", emptySet()) ?: emptySet()
    fun blockGames(c: Context) = prefs(c).getBoolean("blockGames", false)
    fun blockedSites(c: Context) = prefs(c).getString("blockedSites", "") ?: ""
    fun dnsHost(c: Context) = prefs(c).getString("dnsHost", "") ?: ""

    fun saveAppBlocks(c: Context, games: Boolean, pkgs: Set<String>) {
        prefs(c).edit().putBoolean("blockGames", games)
            .putStringSet("blockedPkgs", HashSet(pkgs)).apply()
        applyAppBlocks(c)
    }

    /** Suspends chosen apps, plus every app that declares itself a game (if enabled). */
    fun applyAppBlocks(c: Context) {
        val d = dpm(c); val a = admin(c); val p = prefs(c)
        val target = HashSet<String>(blockedPackages(c))
        if (blockGames(c)) {
            c.packageManager.getInstalledApplications(0)
                .filter { it.category == ApplicationInfo.CATEGORY_GAME }
                .forEach { target.add(it.packageName) }
        }
        target.removeAll(NEVER_SUSPEND)
        target.remove(c.packageName)
        val previous = p.getStringSet("suspended", emptySet()) ?: emptySet()
        val release = previous.filter { it !in target }
        if (release.isNotEmpty()) d.setPackagesSuspended(a, release.toTypedArray(), false)
        if (target.isNotEmpty()) d.setPackagesSuspended(a, target.toTypedArray(), true)
        p.edit().putStringSet("suspended", HashSet(target)).apply()
    }

    fun saveSiteBlocks(c: Context, sites: String, dns: String): String {
        prefs(c).edit().putString("blockedSites", sites).putString("dnsHost", dns.trim()).apply()
        return applySiteBlocks(c)
    }

    /** Chrome gets a URL blocklist. A filtering Private DNS covers every browser. */
    fun applySiteBlocks(c: Context): String {
        val d = dpm(c); val a = admin(c); val p = prefs(c)
        val list = blockedSites(c).split('\n', ',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
        val chrome = Bundle()
        if (list.isNotEmpty()) {
            chrome.putString("URLBlocklist", JSONArray(list).toString())
            chrome.putInt("IncognitoModeAvailability", 1)
            chrome.putString("DnsOverHttpsMode", "off")
        }
        d.setApplicationRestrictions(a, "com.android.chrome", chrome)

        var msg = "Saved."
        val host = dnsHost(c)
        val lock = mutableListOf(UserManager.DISALLOW_CONFIG_VPN)
        if (Build.VERSION.SDK_INT >= 29) lock.add(UserManager.DISALLOW_CONFIG_PRIVATE_DNS)
        if (Build.VERSION.SDK_INT >= 29) {
            if (host.isNotEmpty()) {
                d.clearUserRestriction(a, UserManager.DISALLOW_CONFIG_PRIVATE_DNS)
                val r = try { d.setGlobalPrivateDnsModeSpecifiedHost(a, host) } catch (e: Exception) { -1 }
                if (r == DevicePolicyManager.PRIVATE_DNS_SET_NO_ERROR) {
                    p.edit().putBoolean("dnsSet", true).apply()
                } else {
                    msg = "Saved, but the DNS name could not be set. Check the name and your internet."
                }
            } else if (p.getBoolean("dnsSet", false)) {
                d.setGlobalPrivateDnsModeOpportunistic(a)
                p.edit().putBoolean("dnsSet", false).apply()
            }
        }
        // Stop the child turning off the DNS filter or using a VPN to get around it.
        if (host.isNotEmpty()) lock.forEach { d.addUserRestriction(a, it) }
        else lock.forEach { d.clearUserRestriction(a, it) }
        return msg
    }

    private fun clearBlocks(c: Context) {
        runCatching {
            val d = dpm(c); val a = admin(c)
            val prev = prefs(c).getStringSet("suspended", emptySet()) ?: emptySet()
            if (prev.isNotEmpty()) d.setPackagesSuspended(a, prev.toTypedArray(), false)
            d.setApplicationRestrictions(a, "com.android.chrome", Bundle())
            d.clearUserRestriction(a, UserManager.DISALLOW_CONFIG_VPN)
            if (Build.VERSION.SDK_INT >= 29) {
                d.clearUserRestriction(a, UserManager.DISALLOW_CONFIG_PRIVATE_DNS)
                d.setGlobalPrivateDnsModeOpportunistic(a)
            }
        }
        prefs(c).edit().remove("suspended").remove("blockedPkgs").remove("blockGames")
            .remove("blockedSites").remove("dnsHost").remove("dnsSet").apply()
    }

    // ---- PIN handling: salted SHA-256, with a lockout after wrong tries ----

    fun hasPin(c: Context) = prefs(c).contains("pinHash")

    fun setPin(c: Context, pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs(c).edit()
            .putString("pinSalt", salt.toHex())
            .putString("pinHash", hash(pin, salt))
            .putInt("fails", 0).putLong("lockUntil", 0)
            .apply()
    }

    /** Returns 0 if correct, otherwise seconds to wait (>0) or -1 for a wrong PIN. */
    fun checkPin(c: Context, pin: String): Int {
        val p = prefs(c)
        val wait = (p.getLong("lockUntil", 0) - System.currentTimeMillis()) / 1000
        if (wait > 0) return wait.toInt() + 1
        val salt = p.getString("pinSalt", null)?.hexToBytes() ?: return -1
        if (hash(pin, salt) == p.getString("pinHash", "")) {
            p.edit().putInt("fails", 0).apply()
            return 0
        }
        val fails = p.getInt("fails", 0) + 1
        val lock = if (fails >= 5) System.currentTimeMillis() + 30_000L * (fails - 4) else 0L
        p.edit().putInt("fails", fails).putLong("lockUntil", lock).apply()
        return -1
    }

    private fun hash(pin: String, salt: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(salt + pin.toByteArray()).toHex()

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
    private fun String.hexToBytes() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
