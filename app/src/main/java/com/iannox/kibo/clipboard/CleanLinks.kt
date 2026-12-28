package com.iannox.kibo.clipboard

/** Takes out of the links in a text what only tells who shared them and where. The page they open is the same. */
internal object CleanLinks {
    private val EVERYWHERE = setOf(
        "fbclid", "gclid", "gclsrc", "dclid", "gbraid", "wbraid", "gad_source", "gad_campaignid", "srsltid", "_ga", "_gl", "msclkid", "yclid",
        "twclid", "ttclid", "igsh", "igshid", "mibextid", "mc_cid", "mc_eid", "mkt_tok", "_hsenc", "_hsmi", "hsctatracking", "vero_id",
        "vero_conv", "oly_anon_id", "oly_enc_id", "_openstat", "wickedid", "ef_id", "s_kwcid", "epik"
    )
    private val EVERYWHERE_STARTING = listOf("utm_", "hsa_", "mtm_")

    /** Names that elsewhere may well mean something. A site that ends with a dot has it in many countries. */
    private val ON_SITES = listOf(
        listOf("youtube.com", "youtu.be") to setOf("si", "pp", "feature"),
        listOf("spotify.com") to setOf("si"),
        listOf("instagram.com", "threads.net", "threads.com") to setOf("ig_rid", "xmt"),
        listOf("x.com", "twitter.com") to setOf("s", "t", "ref_src", "ref_url"),
        listOf("facebook.com") to setOf("rdid", "share_url", "__tn__", "__cft__[0]", "ref", "refid", "_rdr"),
        listOf("tiktok.com") to setOf(
            "_t", "_r", "is_from_webapp", "sender_device", "sender_web_id", "share_app_id", "share_item_id", "share_link_id", "u_code", "tt_from"
        ),
        listOf("linkedin.com") to setOf("trk", "trackingid", "lipi", "rcm"),
        listOf("reddit.com") to setOf("share_id"),
        listOf("amazon.") to setOf(
            "ref", "ref_", "qid", "sr", "sprefix", "crid", "dib", "dib_tag", "keywords", "_encoding", "content-id", "pd_rd_i", "pd_rd_r", "pd_rd_w",
            "pd_rd_wg", "pf_rd_p", "pf_rd_r", "pf_rd_s", "pf_rd_t", "pf_rd_i", "pf_rd_m"
        ),
        listOf("ebay.") to setOf("_trkparms", "_trksid"),
        listOf("aliexpress.") to setOf("spm", "scm", "pdp_npi", "pdp_ext_f", "algo_pvid", "algo_exp_id", "curpageloguid", "utparam-url"),
        listOf("google.") to setOf("ved", "ei", "sca_esv", "sxsrf", "gs_lcrp", "gs_lp", "oq", "sclient", "sourceid", "aqs", "uact", "rlz")
    )
    /** What Amazon writes among the folders. */
    private val AMAZON_REF = Regex("/ref=[^/?#]*")

    fun of(text: String): String {
        if ("://" !in text && "www." !in text) return text
        return ClipPieces.LINK.replace(text) {
            val link = ClipPieces.withoutSentenceEnd(it.value)
            clean(link) + it.value.drop(link.length)
        }
    }

    private fun clean(link: String): String {
        val host = "." + hostOf(link)
        val names = ON_SITES.filter { (sites, _) -> sites.any { if (it.endsWith('.')) ".$it" in host else host.endsWith(".$it") } }.flatMap { it.second }
        val beforeFragment = link.substringBefore('#')
        val fragment = link.drop(beforeFragment.length)
        val page = beforeFragment.substringBefore('?').let { if (".amazon." in host) it.replace(AMAZON_REF, "") else it }
        if ('?' !in beforeFragment) return page + fragment
        val kept = beforeFragment.substringAfter('?').split('&').filterNot { field ->
            val name = field.substringBefore('=').lowercase()
            name in EVERYWHERE || name in names || EVERYWHERE_STARTING.any(name::startsWith)
        }
        return page + (if (kept.all { it.isEmpty() }) "" else kept.joinToString("&", prefix = "?")) + fragment
    }

    /** Where [link] goes, in lowercase. */
    fun hostOf(link: String): String =
        link.substringAfter("://").takeWhile { it !in "/?#" }.substringAfterLast('@').substringBefore(':').lowercase()
}
