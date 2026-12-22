package com.bompotis.etesian.store.ui

import android.Manifest
import android.app.Activity
import android.os.Build
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.widget.TextView
import com.bompotis.etesian.store.R
import com.bompotis.etesian.store.StoreApplication
import com.bompotis.etesian.store.data.FdroidApp
import com.bompotis.etesian.store.data.Http
import com.bompotis.etesian.store.install.InstallRules
import com.bompotis.etesian.store.install.Installer

typealias Action = InstallRules.Action

object AppActions {
    private var asked = false

    /**
     * Off Etesian, Android wants two things from the user before a store can install. "Install unknown apps" for
     * the Store: asked first, on its own settings page, because Android stops the Store when it is switched on, so
     * an install started before it would be lost. And notifications, asked once: a confirmation the system wants
     * after the Store was left waits there (Installer.askLater). Installing goes on whatever the answer to that one.
     */
    fun allowedToInstall(activity: Activity): Boolean {
        if (StoreApplication.get(activity).installer.privileged) return true
        if (!activity.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(activity, R.string.allow_installs_first, Toast.LENGTH_LONG).show()
            activity.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + activity.packageName)),
            )
            return false
        }
        if (!asked && Build.VERSION.SDK_INT >= 33 &&
            activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            asked = true
            activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        return true
    }

    fun installedInfo(ctx: Context, pkg: String): PackageInfo? = try {
        ctx.packageManager.getPackageInfo(
            pkg, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
        )
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    /** True when F-Droid's build is signed like the installed copy (so it can update it). */
    fun signerMatches(info: PackageInfo, app: FdroidApp): Boolean {
        val wanted = app.suggested.signers
        if (wanted.isEmpty()) return true
        val signers = info.signingInfo?.apkContentsSigners ?: return false
        return signers.any { Http.sha256(it.toByteArray()) in wanted }
    }

    fun action(ctx: Context, app: FdroidApp, info: PackageInfo? = installedInfo(ctx, app.packageName)): Action =
        InstallRules.action(
            installed = info?.longVersionCode,
            suggested = app.suggested.versionCode,
            signerMatches = info != null && signerMatches(info, app),
            launchable = ctx.packageManager.getLaunchIntentForPackage(app.packageName) != null,
        )

    /** The installed apps the catalogue has a newer version of, signed like the copy on the phone; by name. */
    fun updates(ctx: Context, idx: com.bompotis.etesian.store.data.RepoIndex): List<FdroidApp> =
        ctx.packageManager.getInstalledPackages(
            PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
        ).mapNotNull { info ->
            val a = idx.apps[info.packageName] ?: return@mapNotNull null
            if (action(ctx, a, info) == Action.UPDATE) a else null
        }.sortedBy { it.name.lowercase() }

    /** Styles [button] for [app]'s current action or install progress. */
    fun bind(button: TextView, app: FdroidApp) {
        val ctx = button.context
        val state = StoreApplication.get(ctx).installer.state(app.packageName)
        if (state != null) {
            button.setBackgroundResource(R.drawable.btn_grey)
            button.text = when (state) {
                is Installer.State.Queued -> ctx.getString(R.string.action_waiting)
                is Installer.State.Downloading ->
                    if (state.percent >= 0) "${state.percent}%" else ctx.getString(R.string.action_downloading)
                is Installer.State.Installing -> ctx.getString(R.string.action_installing)
                is Installer.State.Uninstalling -> ctx.getString(R.string.action_uninstall)
            }
            button.isEnabled = state is Installer.State.Queued || state is Installer.State.Downloading
            return
        }
        button.isEnabled = true
        when (action(ctx, app)) {
            Action.INSTALL -> {
                button.setBackgroundResource(R.drawable.btn_green)
                button.setText(R.string.action_install)
            }
            Action.UPDATE -> {
                button.setBackgroundResource(R.drawable.btn_blue)
                button.setText(R.string.action_update)
            }
            Action.OPEN -> {
                button.setBackgroundResource(R.drawable.btn_grey)
                button.setText(R.string.action_open)
            }
            Action.INSTALLED -> {
                button.setBackgroundResource(R.drawable.btn_grey)
                button.setText(R.string.action_installed)
                button.isEnabled = false
            }
        }
    }

    /** Click on the action button: install/update/open, or cancel a pending download. */
    fun perform(activity: Activity, app: FdroidApp) {
        val installer = StoreApplication.get(activity).installer
        if (installer.state(app.packageName) != null) {
            installer.cancel(app.packageName)
            return
        }
        when (action(activity, app)) {
            Action.INSTALL, Action.UPDATE -> {
                if (!allowedToInstall(activity)) return
                installer.install(app)
            }
            Action.OPEN -> activity.packageManager.getLaunchIntentForPackage(app.packageName)
                ?.let { activity.startActivity(it) }
            Action.INSTALLED -> Unit
        }
    }
}
