package io.github.negineri.questreader.opds

/** 1 ページ分のカタログ。 */
data class CatalogPage(
    val title: String,
    val url: String,
    val navigation: List<NavigationItem>,
    val books: List<BookItem>,
    val nextUrl: String?,
    /** `{searchTerms}` を含む Atom 検索 URL、または OpenSearch 記述文書の URL。 */
    val search: SearchLink?,
)

data class NavigationItem(
    val title: String,
    val url: String,
    val count: Int?,
)

data class BookItem(
    val id: String,
    val title: String,
    val authors: List<String>,
    val summary: String?,
    val thumbnailUrl: String?,
    val coverUrl: String?,
    val acquisitions: List<Acquisition>,
    /** OPDS-PSE でページ単位に読めるなら、そのリンク。 */
    val stream: PseStream? = null,
) {
    val epub: Acquisition? get() = acquisitions.firstOrNull { it.type == MIME_EPUB }

    companion object {
        const val MIME_EPUB = "application/epub+zip"
    }
}

data class Acquisition(val url: String, val type: String?)

sealed interface SearchLink {
    data class Template(val template: String) : SearchLink
    data class OpenSearchDescription(val url: String) : SearchLink
}
