package de.crysxd.pocketknife.feature.pro

/**
 * Which apps may read PocketKnife's owner status on Android (OctoApp handoff contract section 10): the SHA-256 of the signing certificate of
 * the calling package must be in the allowlist. OctoApp's debug certificate is only accepted by debug builds.
 */
object OctoAppCallerPolicy {
    /** OctoApp debug signing certificate (the default Android debug key), SHA-256. Only for PocketKnife debug builds. */
    const val OCTOAPP_DEBUG_CERTIFICATE = "37:91:9E:8D:92:3F:D4:47:DD:21:37:26:1A:D0:5E:8C:D7:FF:E8:52:B0:98:83:5F:29:FE:DB:2C:0E:4A:93:2E"

    /** OctoApp from Google Play: Google's Play App Signing key (Play Console > App integrity), SHA-256. */
    const val OCTOAPP_PLAY_CERTIFICATE = "6A:5F:03:A6:CB:0E:44:66:6D:A8:51:9D:A3:04:11:2C:01:42:70:6E:26:4B:34:0A:26:ED:B8:9B:BB:DB:BA:66"

    /** OctoApp release APKs signed with OctoApp's upload key (beta / sideload), SHA-256. */
    const val OCTOAPP_UPLOAD_CERTIFICATE = "A9:54:1F:3F:39:47:04:51:D0:38:38:90:7C:35:00:79:84:DE:A2:90:7A:6B:26:95:B7:A1:C1:7B:A8:73:78:BE"

    /** Certificates accepted by every build (blank entries are skipped). */
    val releaseCertificates: List<String> = listOf(OCTOAPP_PLAY_CERTIFICATE, OCTOAPP_UPLOAD_CERTIFICATE)

    fun allowlist(debugBuild: Boolean): Set<String> = buildSet {
        releaseCertificates.filter { it.isNotBlank() }.forEach { add(normalize(it)) }
        if (debugBuild) add(normalize(OCTOAPP_DEBUG_CERTIFICATE))
    }

    fun isAllowed(signingCertificates: Collection<String>, debugBuild: Boolean): Boolean {
        val allowed = allowlist(debugBuild)
        return signingCertificates.any { it.isNotBlank() && normalize(it) in allowed }
    }

    fun normalize(certificate: String) = certificate.replace(":", "").replace(" ", "").uppercase()

    /** SHA-256 bytes as colon separated upper case hex, the format keytool prints. */
    fun format(sha256: ByteArray) = sha256.joinToString(":") { (it.toInt() and 0xFF).toString(16).padStart(2, '0').uppercase() }
}
