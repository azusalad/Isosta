package io.github.azusalad.isosta.model

// Result of a user search.  imginn redirects straight to a profile when a query
// has exactly one match, so the search can either produce a list of results or a
// single profile to open directly.
sealed interface SearchResult {
    data class Results(val userList: List<IsostaUser>) : SearchResult
    data class DirectProfile(val user: IsostaUser) : SearchResult
}
