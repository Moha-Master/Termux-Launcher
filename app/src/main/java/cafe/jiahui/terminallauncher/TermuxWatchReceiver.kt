package cafe.jiahui.terminallauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Watches for Termux install/uninstall. Termux owns /data/data/com.termux, which
 *  conflicts with our symlink-mode env, so we drop the symlink and fall back to proot
 *  when Termux appears, and re-attempt the symlink when it goes away. */
class TermuxWatchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val data = intent.data?.toString() ?: return
        if (data.removePrefix("package:") != TERMUX_PKG) return
        val app = context.applicationContext as? App ?: return
        when (intent.action) {
            Intent.ACTION_PACKAGE_ADDED -> app.env.onTermuxInstalled()
            Intent.ACTION_PACKAGE_REMOVED -> app.env.onTermuxRemoved()
        }
    }

    private companion object {
        const val TERMUX_PKG = "com.termux"
    }
}
