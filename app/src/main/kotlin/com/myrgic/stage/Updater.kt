package com.myrgic.stage

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import com.myrgic.stage.core.Release
import com.myrgic.stage.core.Releases
import com.myrgic.stage.core.UpdateException
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Where an update stands. [found] is a newer version, once one is known. */
data class UpdateState(val installed: String, val found: Release? = null, val step: Step = Step.Rest, val note: String? = null) {
    sealed interface Step {
        data object Rest : Step
        data object Checking : Step
        data class Downloading(val part: Float) : Step

        /** Handed to Android, which asks the person and then replaces the app. */
        data object Installing : Step
    }
}

/**
 * Replaces the app with a newer release from GitHub, when the person asks.
 *
 * Before Android sees a download it has to match the digest GitHub gives,
 * carry this app's id and a higher version, and be signed with the key that
 * signed this app. Android then checks the signature again by itself and
 * refuses a package signed with another key.
 */
class Updater(private val context: Context, private val releases: Releases, installed: String = BuildConfig.VERSION_NAME) {
    private val _state = MutableStateFlow(UpdateState(installed))
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    /** Looks once a day. A failure stays quiet and is tried again next time. */
    suspend fun checkDaily(now: Long = System.currentTimeMillis()) {
        if (busy() || now - prefs.getLong(CHECKED, 0) in 0 until TimeUnit.DAYS.toMillis(1)) return
        look(quiet = true)
        if (_state.value.note == null) prefs.edit().putLong(CHECKED, now).apply()
        else _state.value = _state.value.copy(note = null)
    }

    suspend fun check() {
        if (!busy()) look(quiet = false)
    }

    private suspend fun look(quiet: Boolean) {
        val before = _state.value
        if (!quiet) _state.value = before.copy(step = UpdateState.Step.Checking, note = null)
        _state.value = try {
            val found = releases.latest()?.takeIf { it.newerThan(before.installed) }
            before.copy(found = found, step = UpdateState.Step.Rest, note = if (found == null && !quiet) "This is the newest version." else null)
        } catch (e: UpdateException) {
            before.copy(step = UpdateState.Step.Rest, note = e.message)
        }
    }

    suspend fun install() {
        val release = _state.value.found ?: return
        if (busy()) return
        val file = File(context.cacheDir, "update.apk")
        try {
            at(UpdateState.Step.Downloading(0f))
            releases.download(release, file) { part ->
                // One picture per percent is enough.
                val shown = (_state.value.step as? UpdateState.Step.Downloading)?.part ?: 0f
                if (part - shown >= 0.01f) at(UpdateState.Step.Downloading(part))
            }
            withContext(Dispatchers.IO) {
                verify(context, file, release.version)
                at(UpdateState.Step.Installing)
                hand(file)
            }
        } catch (e: UpdateException) {
            stop(e.message)
        } catch (e: IOException) {
            stop("Android did not take the update: ${e.message}")
        } finally {
            // Nothing is left behind, and a cancelled download can be asked for again.
            file.delete()
            if (_state.value.step is UpdateState.Step.Downloading) stop(null)
        }
    }

    private fun busy() = _state.value.step != UpdateState.Step.Rest
    private fun at(step: UpdateState.Step) { _state.value = _state.value.copy(step = step, note = null) }
    private fun stop(note: String?) { _state.value = _state.value.copy(step = UpdateState.Step.Rest, note = note) }

    /** Gives the verified file to Android's installer, which asks the person before it replaces the app. */
    private fun hand(file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("app", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                listen(id)
                // Mutable, because Android writes the outcome into the intent. It is explicit, so only this app gets it.
                val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val answer = Intent(ACTION).setPackage(context.packageName)
                session.commit(PendingIntent.getBroadcast(context, id, answer, mutable or PendingIntent.FLAG_UPDATE_CURRENT).intentSender)
            }
        } catch (e: IOException) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    private fun listen(id: Int) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, id) != id) return
                when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        val ask = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return
                        context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        return
                    }
                    PackageInstaller.STATUS_SUCCESS -> stop(null)
                    PackageInstaller.STATUS_FAILURE_ABORTED -> stop("The update was not installed.")
                    PackageInstaller.STATUS_FAILURE_STORAGE -> stop("There is not enough space for the update.")
                    PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INVALID ->
                        stop("Android refused the update, because it does not fit the installed app.")
                    else -> stop("Android did not install the update.")
                }
                context.unregisterReceiver(this)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    companion object {
        private const val ACTION = "com.myrgic.stage.UPDATE"
        private const val CHECKED = "checked"

        /** Throws unless [file] is [version] of this app, newer than the one installed and signed with the same key. */
        internal fun verify(context: Context, file: File, version: String) {
            val packages = context.packageManager
            val next = packages.getPackageArchiveInfo(file.path, SIGNERS) ?: throw UpdateException("The download is not an app Android can read.")
            val mine = packages.getPackageInfo(context.packageName, SIGNERS)
            refusal(mine, next, version)?.let { throw UpdateException(it) }
        }

        /** Why [next] may not replace [mine], or null when it may. */
        internal fun refusal(mine: PackageInfo, next: PackageInfo, version: String): String? = when {
            next.packageName != mine.packageName -> "The download is a different app, so it was thrown away."
            signers(next).let { it.isEmpty() || it != signers(mine) } -> "The download is not signed with this app's key, so it was thrown away."
            next.versionName != version || PackageInfoCompat.getLongVersionCode(next) <= PackageInfoCompat.getLongVersionCode(mine) ->
                "The download is not the version it claims to be, so it was thrown away."
            else -> null
        }

        /** The certificates that sign the package now. Older ones it can prove are not enough. */
        @Suppress("DEPRECATION")
        private fun signers(p: PackageInfo): Set<Signature> {
            val now = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) p.signingInfo?.apkContentsSigners else null
            return (now ?: p.signatures).orEmpty().toSet()
        }

        // Some versions of Android fill only the old field for a file, so both are asked for.
        @Suppress("DEPRECATION")
        private val SIGNERS = PackageManager.GET_SIGNATURES or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else 0
    }
}
