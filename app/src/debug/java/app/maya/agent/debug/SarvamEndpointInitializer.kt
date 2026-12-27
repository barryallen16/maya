package app.maya.agent.debug

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri

/**
 * Debug builds only: applies a saved Sarvam mock URL when the process starts, before the
 * accessibility service or any screen makes a request. Serves no data and is not exported.
 */
class SarvamEndpointInitializer : ContentProvider() {
    override fun onCreate(): Boolean {
        context?.let { SarvamEndpointOverride.apply(it) }
        return true
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
