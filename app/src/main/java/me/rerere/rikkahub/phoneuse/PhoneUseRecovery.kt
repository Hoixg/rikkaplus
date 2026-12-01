package me.rerere.rikkahub.phoneuse

import android.content.Context
import android.os.Process
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.shizuku.ShizukuCommandRequest
import me.rerere.rikkahub.shizuku.ShizukuManager

internal enum class PhoneUseRecoveryResult { Disabled, ShizukuUnavailable, Failed, Requested }

internal object PhoneUseRecovery {
    // Consent is specific to an installed app and device. Do not export it in app or system backups.
    private fun consentFile(context: Context) = context.noBackupFilesDir.resolve("phone-use-recovery")

    fun isEnabled(context: Context): Boolean = consentFile(context).isFile

    fun setEnabled(context: Context, enabled: Boolean): Boolean = runCatching {
        val file = consentFile(context)
        if (enabled) file.isFile || file.createNewFile() else !file.exists() || file.delete()
    }.getOrDefault(false)

    suspend fun restore(context: Context): PhoneUseRecoveryResult {
        if (!PhoneUseManager.isSupported || !isEnabled(context)) return PhoneUseRecoveryResult.Disabled
        if (!ShizukuManager.isBinderAlive() || !ShizukuManager.isPermissionGranted()) {
            return PhoneUseRecoveryResult.ShizukuUnavailable
        }
        currentCoroutineContext().ensureActive()
        // The checked-but-disconnected case is a two-write restart. Let the bounded command finish
        // restoring the checkbox even if the user cancels the tool call during the restart.
        return withContext(NonCancellable) {
            val service = phoneUseComponent(context)
            // Android assigns a range of 100,000 Linux UIDs to each Android user.
            val userId = Process.myUid() / 100_000
            val result = ShizukuManager.execute(
                context,
                ShizukuCommandRequest(
                    executable = "/system/bin/sh",
                    arguments = listOf(
                        "-c", restorePhoneUseScript, "phone-use-recovery", userId.toString(),
                        service.flattenToString(), service.flattenToShortString(),
                    ),
                    timeoutMs = 4_000,
                ),
            )
            if (result["success"]?.jsonPrimitive?.booleanOrNull == true) PhoneUseRecoveryResult.Requested
            else PhoneUseRecoveryResult.Failed
        }
    }
}

// The service name and Android user come from this installation, never from model arguments.
internal val restorePhoneUseScript = $$"""
    set -ef
    user="$1"
    service="$2"
    short="$3"
    get_services() { /system/bin/settings --user "$user" get secure enabled_accessibility_services; }
    put_services() { /system/bin/settings --user "$user" put secure enabled_accessibility_services "$1"; }
    strip_own_service() {
        others=""
        was_enabled=false
        [ "$1" = null ] && return
        IFS=:
        for entry in $1; do
            case "$entry" in
                "$service"|"$short") was_enabled=true ;;
                "") ;;
                *) others="${others:+$others:}$entry" ;;
            esac
        done
        return 0
    }
    current="$(get_services)"
    strip_own_service "$current"
    if "$was_enabled"; then
        put_services "$others"
        sleep 0.5
        current="$(get_services)"
        strip_own_service "$current"
        # Another caller may have re-enabled it while the system was processing the removal.
        if "$was_enabled"; then exit 0; fi
    fi
    put_services "${others:+$others:}$service"
""".trimIndent()
