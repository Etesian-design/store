package com.bompotis.etesian.store.data.github

/**
 * Debuggable builds only (StoreApplication sets it from MainActivity's "github_base" extra; no other build does):
 * a GitHub API of the test's own on plain HTTP, so an emulator can be shown releases that don't exist on GitHub
 * (an update, a rotated key, a release signed with another key).
 */
object TestHook {
    @Volatile var githubBase: String? = null

    fun allows(url: String): Boolean = githubBase?.let { url.startsWith(it) } == true
}
