package dev.orchard.launcher.system

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageInstaller.SessionParams
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.profileinstaller.DeviceProfileWriter
import androidx.profileinstaller.ProfileInstaller
import dev.orchard.launcher.BuildConfig
import dev.orchard.launcher.data.Quiet
import dev.orchard.launcher.model.Optimizer
import dev.orchard.launcher.model.OptimizerState
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executor
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Has Android compile the launcher to machine code. An app cannot call the compiler, and a sideloaded one is only
 * interpreted at first: every movement seen for the first time stutters while its code is worked out. But Android
 * compiles whatever an installation brings a profile for, so this installs the APK that is running once more over itself,
 * together with the profile that is in it. Settings stay, as with any update.
 */
class SelfOptimizer(
    private val context: Context,
    private val scope: CoroutineScope,
    private val app: ApplicationInfo = context.applicationInfo,
    private val profile: () -> ByteArray? = { installProfile(context) },
) : Optimizer {
    private val prefs = context.getSharedPreferences("system", Context.MODE_PRIVATE)
    private val installer = context.packageManager.packageInstaller
    private val now = MutableStateFlow(OptimizerState.Unknown)
    override val state: StateFlow<OptimizerState> = now.asStateFlow()

    /** Opens the question Android wants to have answered. */
    var ask: (Intent) -> Boolean = { false }

    init {
        scope.launch { now.value = withContext(Dispatchers.IO) { look() } }
    }

    private fun look(): OptimizerState = when {
        isCompiled() -> OptimizerState.Optimized
        Build.VERSION.SDK_INT < Build.VERSION_CODES.P || profile() == null -> OptimizerState.Unsupported
        prefs.getInt(TRIED, 0) == BuildConfig.VERSION_CODE -> OptimizerState.Refused
        else -> OptimizerState.Needed
    }

    /** Android keeps the machine code next to the APK. The file is always there, but next to empty until there is any. */
    private fun isCompiled(): Boolean {
        val instructions = File(app.nativeLibraryDir ?: return false).name
        return File(File(app.sourceDir).parentFile, "oat/$instructions/base.odex").length() > COMPILED_BYTES
    }

    override val offered: Boolean get() = prefs.getInt(OFFERED, 0) == BuildConfig.VERSION_CODE
    override fun markOffered() = prefs.edit { putInt(OFFERED, BuildConfig.VERSION_CODE) }

    /** What to go back to if nothing comes of it. */
    private var before = OptimizerState.Needed

    override fun start() {
        if (now.value == OptimizerState.Working || now.value == OptimizerState.Unsupported) return
        before = now.value
        now.value = OptimizerState.Working
        // Android's installer would lead to this switch as well, but forgets on the way what it was about to install.
        val switch = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
        if (!context.packageManager.canRequestPackageInstalls() && ask(switch)) prefs.edit { putBoolean(ALLOWING, true) }
        else install()
    }

    /** Remembered across restarts: some versions of Android end an app that has just been given this permission. */
    override fun resumed() {
        scope.launch {
            now.first { it != OptimizerState.Unknown }
            if (!prefs.getBoolean(ALLOWING, false)) return@launch
            prefs.edit { remove(ALLOWING) }
            if (now.value == OptimizerState.Optimized || now.value == OptimizerState.Unsupported) return@launch
            if (context.packageManager.canRequestPackageInstalls()) {
                now.value = OptimizerState.Working
                install()
            } else now.value = before
        }
    }

    private fun install() {
        scope.launch {
            val session = try {
                withContext(Quiet) { prepare() }
            } catch (e: Exception) {
                Log.w("Orchard", "Could not prepare the installation", e)
                null
            }
            if (session == null) now.value = OptimizerState.Failed else commit(session)
        }
    }

    private fun prepare(): Int? {
        val profile = profile() ?: return null
        val apk = File(app.sourceDir)
        val params = SessionParams(SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length() + profile.size)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out, 1 shl 16) }
                session.fsync(out)
            }
            // The name ties it to the APK.
            session.openWrite("base.dm", 0, profile.size.toLong()).use { out ->
                out.write(profile)
                session.fsync(out)
            }
        }
        return id
    }

    private fun commit(id: Int) {
        val action = "${context.packageName}.INSTALLED"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != id) return
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    val question = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                    if (question != null && ask(question)) return
                }
                // Success ends this process before anyone could be told.
                Log.i("Orchard", "Not installed: $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                context.unregisterReceiver(this)
                runCatching { installer.abandonSession(id) }
                prefs.edit { remove(TRIED).remove(REOPEN) }
                now.value = if (status == PackageInstaller.STATUS_FAILURE_ABORTED) before else OptimizerState.Failed
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val result = PendingIntent.getBroadcast(context, id, Intent(action).setPackage(context.packageName), PendingIntent.FLAG_UPDATE_CURRENT or mutable)
        // Written now: once Android goes ahead there is no time left to.
        prefs.edit(commit = true) { putInt(TRIED, BuildConfig.VERSION_CODE).putBoolean(REOPEN, true) }
        try {
            installer.openSession(id).use { it.commit(result.intentSender) }
        } catch (e: Exception) {
            Log.w("Orchard", "Could not install", e)
            context.unregisterReceiver(receiver)
            now.value = OptimizerState.Failed
            return
        }
        scope.launch {
            // Android says nothing if its question is simply left standing.
            delay(UNANSWERED_MS)
            if (now.value != OptimizerState.Working) return@launch
            runCatching { context.unregisterReceiver(receiver) }
            runCatching { installer.abandonSession(id) }
            prefs.edit { remove(TRIED).remove(REOPEN) }
            now.value = before
        }
    }

    companion object {
        private const val OFFERED = "optimizer_offered"
        private const val TRIED = "optimizer_tried"
        private const val REOPEN = "optimizer_reopen"
        private const val ALLOWING = "optimizer_allowing"

        /** Long enough for any TV to compile the launcher, which it does before this process is ended. */
        private const val UNANSWERED_MS = 6 * 60_000L

        /** What is left without compiled code is a few dozen kilobytes. */
        private const val COMPILED_BYTES = 1_000_000L

        /** True once after an installation that this class has started. */
        fun shouldReopen(context: Context): Boolean {
            val prefs = context.getSharedPreferences("system", Context.MODE_PRIVATE)
            if (!prefs.getBoolean(REOPEN, false)) return false
            prefs.edit { remove(REOPEN) }
            return true
        }
    }
}

/** The profile in the APK as this version of Android wants it, packed the way an installation brings it along. */
@SuppressLint("RestrictedApi")
private fun installProfile(context: Context): ByteArray? = try {
    val file = File(context.cacheDir, "primary.prof").apply { delete() }
    val quiet = object : ProfileInstaller.DiagnosticsCallback {
        override fun onDiagnosticReceived(code: Int, data: Any?) = Unit
        override fun onResultReceived(code: Int, data: Any?) = Unit
    }
    val writer = DeviceProfileWriter(context.assets, Executor(Runnable::run), quiet, "base.apk", "dexopt/baseline.prof", "dexopt/baseline.profm", file)
    val written = writer.deviceAllowsProfileInstallerAotWrites() && writer.read().transcodeIfNeeded().write()
    val zip = ByteArrayOutputStream()
    if (written) ZipOutputStream(zip).use { it.putNextEntry(ZipEntry("primary.prof")); it.write(file.readBytes()); it.closeEntry() }
    file.delete()
    zip.toByteArray().takeIf { it.isNotEmpty() }
} catch (e: Exception) {
    Log.w("Orchard", "No profile", e)
    null
}

/** The installation has closed the launcher; brings it back where Android allows that. As the default launcher it returns by itself. */
class ReinstalledReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED || !SelfOptimizer.shouldReopen(context)) return
        HomeRequests.deliver(HomeKeyService.running ?: context, HomeRequest.Home)
    }
}
