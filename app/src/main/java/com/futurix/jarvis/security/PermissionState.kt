package com.futurix.jarvis.security

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.futurix.jarvis.control.JarvisAccessibilityService

enum class PermState { GRANTED, DENIED, REVOKED, NOT_REQUESTED, REQUIRES_SYSTEM_SETTINGS }
enum class Perm(val needsSystemSettings: Boolean) { ACCESSIBILITY(true), OVERLAY(true), CAMERA(false), MICROPHONE(false), NOTIFICATIONS(false) }

/** Pure decision: [granted] is the live OS answer; [everGranted]/[requested] are remembered flags. */
fun decidePermState(granted: Boolean, everGranted: Boolean, requested: Boolean, system: Boolean): PermState = when {
    granted -> PermState.GRANTED
    everGranted -> PermState.REVOKED          // user removed it in Android settings: detect and re-ask only when needed
    !requested -> PermState.NOT_REQUESTED
    system -> PermState.REQUIRES_SYSTEM_SETTINGS
    else -> PermState.DENIED
}

/** Reads the live OS state every call (cheap) so a revoked permission is noticed; remembers history in prefs. */
class PermissionStateManager(private val ctx: Context) {
    private val p = ctx.getSharedPreferences("perm_state", Context.MODE_PRIVATE)
    private fun live(x: Perm): Boolean = when (x) {
        Perm.ACCESSIBILITY -> JarvisAccessibilityService.instance != null
        Perm.OVERLAY -> Settings.canDrawOverlays(ctx)
        Perm.CAMERA -> ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        Perm.MICROPHONE -> ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        Perm.NOTIFICATIONS -> android.os.Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, "android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED
    }
    fun markRequested(x: Perm) = p.edit().putBoolean("req_${x.name}", true).apply()
    fun state(x: Perm): PermState {
        val g = live(x)
        if (g) p.edit().putBoolean("ever_${x.name}", true).apply()
        return decidePermState(g, p.getBoolean("ever_${x.name}", false), p.getBoolean("req_${x.name}", false), x.needsSystemSettings)
    }
    fun all(): Map<Perm, PermState> = Perm.values().associateWith { state(it) }
}
