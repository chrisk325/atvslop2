package dev.orchard.launcher.system

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import java.net.URISyntaxException

/**
 * Turns the deep links other apps publish into intents that are safe to start. They come from a database any app can
 * write to, and starting one lends it this launcher's identity, so nothing in them is taken on trust.
 */
object ShelfIntents {
    private const val KEPT_FLAGS = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TASK

    /** The intent as written, minus everything that could be used against us. Null if there is nothing usable. */
    fun parse(uri: String, ownPackage: String): Intent? {
        if (uri.isBlank()) return null
        val intent = try {
            Intent.parseUri(uri, Intent.URI_INTENT_SCHEME)
        } catch (_: URISyntaxException) {
            return null
        }
        val scheme = intent.scheme ?: intent.data?.scheme
        if (scheme == ContentResolver.SCHEME_FILE) return null
        if (intent.data == Uri.EMPTY || intent.data?.toString().isNullOrEmpty() && intent.component == null && intent.action == Intent.ACTION_VIEW) return null
        intent.selector = null
        intent.clipData = null
        intent.sourceBounds = null
        intent.flags = intent.flags and KEPT_FLAGS or Intent.FLAG_ACTIVITY_NEW_TASK
        if (intent.component?.packageName == ownPackage || intent.`package` == ownPackage) return null
        return intent
    }

    /** What to try, best first: the publishing app itself, then for plain links whoever else opens them. */
    fun candidates(uri: String, publisher: String, context: Context): List<Intent> {
        val parsed = parse(uri, context.packageName) ?: return emptyList()
        if (parsed.component != null) return listOf(parsed).filter { it.mayStart(context) }
        val inPublisher = Intent(parsed).setPackage(publisher)
        val anywhere = Intent(parsed).setPackage(null).takeIf { parsed.action == Intent.ACTION_VIEW && parsed.data != null }
        return listOfNotNull(inPublisher, anywhere).filter { it.mayStart(context) }
    }

    private fun Intent.mayStart(context: Context): Boolean {
        val target = context.packageManager.resolveActivity(this, 0)?.activityInfo ?: return false
        return mayStart(target, context.packageName) && (target.permission == null || context.checkSelfPermission(target.permission) == GRANTED)
    }

    fun mayStart(target: ActivityInfo, ownPackage: String): Boolean = target.exported && target.packageName != ownPackage

    private const val GRANTED = android.content.pm.PackageManager.PERMISSION_GRANTED
}
