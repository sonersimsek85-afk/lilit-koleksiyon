version = 1

cloudstream {
    authors     = listOf("BTcozum")
    language    = "tr"
    description = "puhutv resmi katalog (dizi, film, orijinal) ve HLS oynatma"

    /**
     * Status int as the following:
     * 0: Down
     * 1: Ok
     * 2: Slow
     * 3: Beta only
    **/
    status  = 1
    tvTypes = listOf("TvSeries", "Movie")
    iconUrl = "https://www.google.com/s2/favicons?domain=puhutv.com&sz=%size%"
}
