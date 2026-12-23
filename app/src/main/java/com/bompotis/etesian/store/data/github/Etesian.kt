package com.bompotis.etesian.store.data.github

/**
 * Etesian's own apps: their GitHub repositories are in the Store as it comes, and their releases must be signed with
 * the Etesian app key. A release carries that key's certificate SHA-256 ([KEY], from the key that signs the release
 * itself); a build without it (a debug build, the build inside an Android tree) trusts the key of the first release
 * it sees, as for any other repository.
 */
object Etesian {
    class App(
        val repo: String,
        val packageName: String,
        val name: String,
        val summary: String,
        /** Keys of its releases before the Etesian app key; later releases prove the change (Android's key rotation). */
        val earlierKeys: Set<String> = emptySet(),
    )

    /** Set when the Store starts, from the build's own value (the string etesian_key_sha256); "" when it has none. */
    @Volatile var KEY: String = ""

    /** Apps join this list as they are first released. */
    val APPS = listOf(
        App(
            "Etesian-design/glance", "com.bompotis.etesian.glance", "Glance",
            "Your day on one page: news, cards, search and an assistant",
            setOf("202f323494f14538531f1675ece38c900a9d8e7902bca381c20f7847d8bf7804"),
        ),
        App(
            "Etesian-design/launcher", "com.bompotis.etesian.launcher", "Launcher",
            "A home screen in the style of the Nokia N9: views you order, widgets, gestures",
        ),
        App("Etesian-design/store", "com.bompotis.etesian.store", "Store", "Apps from F-Droid and from GitHub repositories"),
    )

    fun app(repo: String): App? = APPS.firstOrNull { it.repo.equals(repo, ignoreCase = true) }

    /** The keys accepted for [app] before any release was seen. */
    fun pins(app: App, key: String = KEY): Set<String> = (if (key.isEmpty()) emptySet() else setOf(key)) + app.earlierKeys
}
