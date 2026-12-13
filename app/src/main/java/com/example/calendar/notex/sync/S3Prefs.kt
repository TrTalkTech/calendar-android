package com.example.calendar.notex.sync

// FORK of NoteX app.notex (branch cursor/notex-task-ux-67b7, 2026-12-11).
// Embedded in Calendar for the tasks UX, vault, S3, and archive export.


import android.content.Context

class S3Prefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * First launch (no saved endpoint) starts on NoteX's **tasks** folder on NAS MinIO:
     * `http://192.168.3.29:9000` / `obsidian-oleg` / `00 - Mobile/Tasks` / VAULT_FOLDER / path-style.
     * (Not the vault root `00 - Mobile` — that is NoteX notes+tasks.)
     * Access/secret keys stay empty until the user enters them or prefs are seeded.
     */
    fun load(): S3Config {
        val virgin = !prefs.contains("endpoint")
        return S3Config(
            endpoint = if (virgin) {
                DEFAULT_ENDPOINT
            } else {
                prefs.getString("endpoint", "").orEmpty()
            },
            region = prefs.getString("region", if (virgin) DEFAULT_REGION else "ru-msk")
                .orEmpty()
                .ifBlank { if (virgin) DEFAULT_REGION else "ru-msk" },
            bucket = if (virgin) {
                DEFAULT_BUCKET
            } else {
                prefs.getString("bucket", "").orEmpty()
            },
            accessKey = prefs.getString("accessKey", "").orEmpty(),
            secretKey = prefs.getString("secretKey", "").orEmpty(),
            pathStyle = prefs.getBoolean("pathStyle", virgin),
            prefix = if (virgin) {
                DEFAULT_PREFIX
            } else {
                prefs.getString("prefix", "").orEmpty()
            },
            mode = when {
                virgin -> S3Mode.VAULT_FOLDER
                prefs.getString("mode", S3Mode.ARCHIVE.name) == S3Mode.VAULT_FOLDER.name -> S3Mode.VAULT_FOLDER
                else -> S3Mode.ARCHIVE
            },
            syncDeletions = prefs.getBoolean("syncDeletions", true),
        )
    }

    fun save(config: S3Config) {
        prefs.edit()
            .putString("endpoint", config.endpoint.trim())
            .putString("region", config.region.trim().ifBlank { "ru-msk" })
            .putString("bucket", config.bucket.trim())
            .putString("accessKey", config.accessKey.trim())
            .putString("secretKey", config.secretKey)
            .putBoolean("pathStyle", config.pathStyle)
            .putString("prefix", config.prefix.trim())
            .putString("mode", config.mode.name)
            .putBoolean("syncDeletions", config.syncDeletions)
            .apply()
    }

    fun clearSecrets() {
        prefs.edit()
            .remove("accessKey")
            .remove("secretKey")
            .remove("verified")
            .apply()
    }

    fun verifiedFingerprint(): String = prefs.getString("verified", "").orEmpty()

    fun setVerified(fingerprint: String, atMillis: Long) {
        prefs.edit().putString("verified", fingerprint).putLong("verifiedAt", atMillis).apply()
    }

    fun verifiedAt(): Long = prefs.getLong("verifiedAt", 0L)

    fun lastSync(): Long = prefs.getLong("lastSync", 0L)

    fun setLastSync(value: Long) {
        prefs.edit().putLong("lastSync", value).apply()
    }

    companion object {
        const val PREFS = "notex_s3"
        /** QNAP MinIO on LAN — NoteX vault is `00 - Mobile`; Calendar syncs only its Tasks subfolder. */
        const val DEFAULT_ENDPOINT = "http://192.168.3.29:9000"
        const val DEFAULT_REGION = "us-east-1"
        const val DEFAULT_BUCKET = "obsidian-oleg"
        const val DEFAULT_PREFIX = "00 - Mobile/Tasks"
    }
}
