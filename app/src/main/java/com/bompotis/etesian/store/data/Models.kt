package com.bompotis.etesian.store.data

class Version(
    val versionName: String,
    val versionCode: Long,
    /** Path relative to the repo, starting with '/'. */
    val apkName: String,
    val sha256: String,
    val size: Long,
    val minSdk: Int,
    val permissions: List<String>,
    /** Lower-case hex SHA-256 of the APK signing certificate(s). */
    val signers: List<String>,
    val added: Long,
)

class FdroidApp(
    val packageName: String,
    val name: String,
    val summary: String,
    val description: String,
    val author: String?,
    val license: String?,
    val webSite: String?,
    val icon: String?,
    val categories: List<String>,
    val screenshots: List<String>,
    val added: Long,
    val lastUpdated: Long,
    val suggested: Version,
) {
    /** The repository it comes from: its icon, screenshots and APK are under this address. */
    var repo: String = Repos.FDROID
    /** "owner/name" when it comes from a GitHub repository's releases; its files then carry whole addresses. */
    var github: String? = null
    /** One of Etesian's own apps. */
    var etesian: Boolean = false
    fun file(path: String) = repo + path
}

class Category(val id: String, val name: String)

class RepoIndex(val timestamp: Long, val apps: Map<String, FdroidApp>, categoryList: List<Category>) {
    /** Etesian's own apps, and the ones from GitHub repositories the user added, by name. */
    val etesian: List<FdroidApp> = apps.values.filter { it.etesian }.sortedBy { it.name.lowercase() }
    val fromGithub: List<FdroidApp> = apps.values.filter { it.github != null && !it.etesian }.sortedBy { it.name.lowercase() }
    val byUpdated: List<FdroidApp> = apps.values.sortedByDescending { it.lastUpdated }
    val byAdded: List<FdroidApp> = apps.values.sortedByDescending { it.added }
    val categoryCounts: Map<String, Int> =
        apps.values.flatMap { it.categories }.groupingBy { it }.eachCount()
    val categories: List<Category> = run {
        val known = categoryList.associateBy { it.id }
        // Include categories used by apps but missing from repo metadata.
        (categoryCounts.keys.map { known[it] ?: Category(it, it) })
            .sortedBy { it.name.lowercase() }
    }

    /** The name of [app]'s first category, for the line under its own. */
    fun categoryName(app: FdroidApp): String? = app.categories.firstOrNull()?.let { id -> names[id] ?: id }
    private val names: Map<String, String> by lazy { categories.associate { it.id to it.name } }

    /** An app whose icon stands for a category in the list: the newest there that has one. */
    val categoryFaces: Map<String, FdroidApp> by lazy {
        val faces = HashMap<String, FdroidApp>()
        val used = HashSet<String>()
        for (c in categories) {
            val a = byUpdated.firstOrNull { c.id in it.categories && it.icon != null && it.packageName !in used } ?: continue
            used += a.packageName
            faces[c.id] = a
        }
        faces
    }

    fun inCategory(id: String) = byUpdated.filter { id in it.categories }

    fun search(query: String): List<FdroidApp> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return apps.values.mapNotNull { a ->
            val n = a.name.lowercase()
            val score = when {
                n == q -> 0
                n.startsWith(q) -> 1
                n.contains(q) -> 2
                a.summary.lowercase().contains(q) -> 3
                a.packageName.contains(q) -> 4
                else -> return@mapNotNull null
            }
            score to a
        }.sortedWith(compareBy({ it.first }, { it.second.name.lowercase() })).map { it.second }
    }
}
