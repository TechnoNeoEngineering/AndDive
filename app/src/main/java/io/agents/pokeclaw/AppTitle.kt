package io.agents.pokeclaw

import android.content.Context

/** PackageInfo reads the installed manifest, including build-variant overrides. */
@Suppress("DEPRECATION")
fun Context.appVersionSuffix(): String {
    val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
    return if (version.isBlank()) "" else " ".repeat(7) + version
}

fun Context.appDisplayTitle(): String = getString(R.string.app_name) + appVersionSuffix()
