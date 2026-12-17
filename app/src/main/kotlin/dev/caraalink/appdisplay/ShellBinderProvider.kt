package dev.caraalink.appdisplay

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle

/**
 * Where [ShellMain] hands over the car apps' shell service. Exported, because the shell is another
 * user, but it only takes a binder from the shell (or root) carrying the token the app gave the
 * process it started; anything else is refused. It holds no data.
 */
class ShellBinderProvider : ContentProvider() {

    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val uid = Binder.getCallingUid()
        val binder = extras?.getBinder(EXTRA_BINDER)
        val ok = method == METHOD_ATTACH && accepts(uid, extras?.getString(EXTRA_TOKEN), AppDisplayClient.token(context!!)) &&
            binder != null && AppDisplayClient.attach(context!!, binder)
        return Bundle().apply { putBoolean(EXTRA_OK, ok) }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        const val METHOD_ATTACH = "attach"
        const val EXTRA_BINDER = "binder"
        const val EXTRA_TOKEN = "token"
        const val EXTRA_OK = "ok"

        fun authority(pkg: String) = "$pkg.shell"

        /** Only the shell (2000) or root (0), and only with the token of the process this app started. */
        internal fun accepts(callingUid: Int, token: String?, expected: String?): Boolean =
            (callingUid == 2000 || callingUid == 0) && !token.isNullOrEmpty() && token == expected
    }
}
