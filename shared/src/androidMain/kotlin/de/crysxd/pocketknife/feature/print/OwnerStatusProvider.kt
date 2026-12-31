package de.crysxd.pocketknife.feature.print

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Bundle
import de.crysxd.pocketknife.feature.pro.OctoAppCallerPolicy
import io.github.aakira.napier.Napier
import java.io.File
import java.security.MessageDigest

/**
 * Read-only owner status for OctoApp (OctoApp handoff contract section 10). Only `call("owner")`, only for OctoApp. Serves the document the app
 * wrote ([AndroidOctoApp.writeOwnerStatus]); a cold process start answers from that file without waiting for the app graph.
 */
class OwnerStatusProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        if (method != METHOD_OWNER) throw UnsupportedOperationException("Unsupported method")
        val context = requireNotNull(context)
        if (!isAllowedUid(context, Binder.getCallingUid())) throw SecurityException("Caller is not allowed")
        val document = file(context).takeIf { it.exists() }?.readText() ?: throw UnsupportedOperationException("No owner status yet")
        Napier.i(tag = TAG, message = "Serving the owner status")
        return Bundle().apply { putString(RESULT_JSON, document) }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor =
        throw UnsupportedOperationException()

    override fun getType(uri: Uri): String = throw UnsupportedOperationException()
    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()

    companion object {
        const val METHOD_OWNER = "owner"
        const val RESULT_JSON = "json"
        private const val TAG = "OwnerStatusProvider"

        fun file(context: Context): File = File(context.filesDir, "owner-status.v1.json")

        private fun isAllowedUid(context: Context, uid: Int): Boolean {
            val debugBuild = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
            return context.packageManager.getPackagesForUid(uid).orEmpty().any { isAllowedPackage(context, it, debugBuild) }
        }

        private fun isAllowedPackage(context: Context, packageName: String, debugBuild: Boolean): Boolean {
            // GET_SIGNING_CERTIFICATES needs API 28; PocketKnife needs 29. Fail closed anyway.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
            return try {
                val info = context.packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                val signing = info.signingInfo ?: return false
                val signers = if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory
                val hashes = signers.orEmpty().map { OctoAppCallerPolicy.format(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }
                OctoAppCallerPolicy.isAllowed(hashes, debugBuild = debugBuild).also {
                    if (!it) Napier.w(tag = TAG, message = "Rejected a caller of the owner status (certificates: ${hashes.joinToString()})")
                }
            } catch (e: Exception) {
                Napier.w(tag = TAG, message = "Unable to verify a caller of the owner status", throwable = e)
                false
            }
        }
    }
}
