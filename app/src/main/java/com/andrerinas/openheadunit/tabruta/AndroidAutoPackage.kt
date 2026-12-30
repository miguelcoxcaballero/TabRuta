package com.andrerinas.openheadunit.tabruta

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import com.andrerinas.openheadunit.connection.self.SelfLauncherManager

/** Discover the installed Android Auto service even on devices with no launcher icon. */
internal object AndroidAutoPackage {
    const val NAME = SelfLauncherManager.AA_PACKAGE
    enum class State { READY, MISSING, DISABLED, UNVERIFIED }
    data class Install(val state: State, val version: String = "", val code: Long = 0) {
        val canImport get() = state == State.MISSING || state == State.READY
    }

    @Suppress("DEPRECATION")
    fun read(ctx: Context): Install {
        val pm = ctx.packageManager
        val info = try {
            pm.getPackageInfo(NAME, PackageManager.MATCH_DISABLED_COMPONENTS or PackageManager.GET_SIGNING_CERTIFICATES)
        } catch (_: PackageManager.NameNotFoundException) {
            return Install(State.MISSING)
        } catch (_: SecurityException) {
            return Install(State.UNVERIFIED)
        }
        val app = info.applicationInfo ?: return Install(State.UNVERIFIED)
        val factory = app.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        val state = when {
            !factory && !signed(info) -> State.UNVERIFIED
            !app.enabled || app.flags and ApplicationInfo.FLAG_SUSPENDED != 0 -> State.DISABLED
            else -> State.READY
        }
        return Install(state, info.versionName.orEmpty().removeSuffix("-release"), info.longVersionCode)
    }

    fun signed(info: PackageInfo): Boolean {
        if (info.packageName != NAME) return false
        val signatures = info.signingInfo ?: return false
        val signers = signatures.apkContentsSigners ?: return false
        if (signers.isEmpty()) return false
        if (signatures.hasMultipleSigners()) return signers.all { AndroidAutoBundle.isGoogleSigner(it.toByteArray()) }
        return (signatures.signingCertificateHistory ?: signers).any {
            AndroidAutoBundle.isGoogleSigner(it.toByteArray())
        }
    }

    @Suppress("DEPRECATION")
    fun verify(ctx: Context, file: java.io.File): PackageInfo {
        val info = ctx.packageManager.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
        if (info == null || !signed(info) || info.applicationInfo == null) throw AndroidAutoBundle.WrongFile()
        if (info.applicationInfo!!.minSdkVersion > android.os.Build.VERSION.SDK_INT)
            throw AndroidAutoBundle.UnsupportedSdk()
        val previous = read(ctx)
        if (!previous.canImport) throw AndroidAutoBundle.WrongFile()
        if (info.longVersionCode <= previous.code) throw AndroidAutoBundle.OldVersion()
        return info
    }

    private fun open(ctx: Context, vararg choices: Intent) {
        for (intent in choices) {
            if (runCatching { ctx.startActivity(intent) }.isSuccess) return
        }
        Toast.makeText(ctx, "Android no ha podido abrir esta opción.", Toast.LENGTH_LONG).show()
    }

    private fun details() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + NAME))

    fun settings(ctx: Context) {
        if (read(ctx).state != State.READY) return open(ctx, details())
        open(ctx,
            Intent(NAME + ".SETTINGS").setPackage(NAME),
            Intent(Intent.ACTION_APPLICATION_PREFERENCES).setPackage(NAME),
            Intent().setClassName(NAME, NAME + ".companion.settings.DefaultSettingsActivity"),
            details())
    }

    fun play(ctx: Context) = open(ctx,
        Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + NAME)).setPackage("com.android.vending"),
        Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + NAME)))

    fun download(ctx: Context, page: String) {
        val selected = page.takeIf { it.startsWith(AndroidAutoReleases.INDEX) } ?: AndroidAutoReleases.INDEX
        open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(selected)))
    }
}
