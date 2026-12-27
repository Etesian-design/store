package com.bompotis.etesian.store.data.github

import com.bompotis.etesian.store.R

/**
 * Etesian's own apps: their GitHub repositories are in the Store as it comes, and their releases must be signed with
 * the Etesian app key. A release carries that key's certificate SHA-256 ([KEY], from the key that signs the release
 * itself); a build without it (a debug build, the build inside an Android tree) trusts the key of the first release
 * it sees, as for any other repository. An app that is signed with a key of its own names it ([App.ownKey]), and only
 * that one is accepted for it.
 */
object Etesian {
    class App(
        val repo: String,
        val packageName: String,
        val name: String,
        val summary: String,
        /** Its icon until a release of it was read, which has its own. */
        val icon: Int,
        /** Keys of its releases before the Etesian app key; later releases prove the change (Android's key rotation). */
        val earlierKeys: Set<String> = emptySet(),
        /** The key of an app that the Etesian app key doesn't sign. */
        val ownKey: String? = null,
    )

    /** Set when the Store starts, from the build's own value (the string etesian_key_sha256); "" when it has none. */
    @Volatile var KEY: String = ""

    /** Apps join this list as they are first released. */
    val APPS = listOf(
        App(
            "Etesian-design/glance", "com.bompotis.etesian.glance", "Glance",
            "Your day on one page: news, cards, search and an assistant",
            R.drawable.app_glance,
            setOf("202f323494f14538531f1675ece38c900a9d8e7902bca381c20f7847d8bf7804"),
        ),
        App(
            "Etesian-design/launcher", "com.bompotis.etesian.launcher", "Launcher",
            "A home screen in the style of the Nokia N9: views you order, widgets, gestures",
            R.drawable.app_launcher,
        ),
        App(
            "Etesian-design/messaging", "com.bompotis.etesian.messaging", "Messaging",
            "Texts, chats and your own AI agents in one list, in the style of the Nokia N9",
            R.drawable.app_messaging,
        ),
        App(
            "Etesian-design/contacts", "com.bompotis.etesian.contacts", "Contacts",
            "Your phone's contacts in the style of the Nokia N9: search, fast scroll, groups, import and export",
            R.drawable.app_contacts,
        ),
        App(
            "Etesian-design/calendar", "com.bompotis.etesian.calendar", "Calendar",
            "Month, week, day and agenda in the style of the Nokia N9, with reminders and widgets",
            R.drawable.app_calendar,
        ),
        App(
            "Etesian-design/feeds", "com.bompotis.etesian.feeds", "Feeds",
            "A reader for RSS and Atom feeds in the style of the Nokia N9, with sync",
            R.drawable.app_feeds,
        ),
        App(
            "Etesian-design/browser", "com.bompotis.etesian.browser", "Browser",
            "A web browser based on Firefox for Android, in the style of the Nokia N9. Not made or supported by Mozilla",
            R.drawable.app_browser,
        ),
        App(
            "Phorepoc/cloud-companion", "com.bompotis.cloudcompanion", "Cloud Companion",
            "The app for your own Cloud Companion server: chats, texts, mail, contacts, calendar, files and its browser",
            R.drawable.app_cloud_companion,
            ownKey = "856d41c1203267412dc716ff275cb929331521bccdf7bedf464da950177dc34b",
        ),
        App("Etesian-design/store", "com.bompotis.etesian.store", "Store", "Apps from F-Droid and from GitHub repositories", R.mipmap.ic_launcher),
    )

    fun app(repo: String): App? = APPS.firstOrNull { it.repo.equals(repo, ignoreCase = true) }

    /** The keys accepted for [app] before any release was seen. */
    fun pins(app: App, key: String = KEY): Set<String> =
        app.ownKey?.let(::setOf) ?: ((if (key.isEmpty()) emptySet() else setOf(key)) + app.earlierKeys)
}
