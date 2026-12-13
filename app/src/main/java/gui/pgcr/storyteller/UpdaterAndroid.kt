package gui.pgcr.storyteller

import android.content.Intent
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

// ---------------------------------------------------------------------------
// Atualizador: parte ANDROID (versão instalada, qual arquivo da release serve, instalar o APK).
// No Windows este arquivo terá as mesmas funções: installedVersionName/installedUpdateTime (versão do app),
// isInstallerAsset (.msi/.exe), installerFileName ("update.msi") e installUpdate (abrir o instalador e fechar o app).
// ---------------------------------------------------------------------------

/** O arquivo anexado à release serve para este sistema? (No Android: o APK.) */
internal fun isInstallerAsset(name: String): Boolean = name.endsWith(".apk", ignoreCase = true)

/** Nome do arquivo baixado no cache. */
internal fun installerFileName(): String = "update.apk"

internal fun installedVersionName(context: PlatformContext): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"

internal fun installedUpdateTime(context: PlatformContext): Long =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)

/** Abre o instalador do sistema com o APK. Se a permissão de "instalar apps desconhecidos" faltar, abre a tela dela. */
internal fun installUpdate(context: PlatformContext, apk: File): InstallStart {
    return try {
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, parsePlatformUri("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return InstallStart.NEEDS_PERMISSION
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        InstallStart.STARTED
    } catch (_: Exception) {
        InstallStart.FAILED
    }
}
