package com.iannox.kibo.clipboard

import org.junit.Assert.assertEquals
import org.junit.Test

class CleanLinksTest {
    private fun becomes(expected: String, link: String) = assertEquals(expected, CleanLinks.of(link))
    private fun stays(text: String) = becomes(text, text)

    @Test
    fun dropsWhatTellsWhoSharedIt() {
        becomes("https://example.org/a", "https://example.org/a?utm_source=x&utm_medium=y&fbclid=abc")
        becomes("https://example.org/a?id=7&page=2#top", "https://example.org/a?id=7&UTM_Campaign=x&page=2&gclid=q#top")
        becomes("https://www.instagram.com/reel/Abc/", "https://www.instagram.com/reel/Abc/?igsh=MWQ1ZGUxMzBkMA==")
        becomes("https://youtu.be/abc?t=42", "https://youtu.be/abc?si=XyZ&t=42")
        becomes("https://x.com/a/status/1", "https://x.com/a/status/1?s=20&t=abc")
        becomes("https://www.amazon.it/dp/B0ABC?th=1", "https://www.amazon.it/dp/B0ABC/ref=sr_1_3?crid=1&keywords=a&th=1&sr=8-3")
    }

    @Test
    fun keepsWhatThePageNeeds() {
        stays("https://example.org/search?q=utm_source&s=20&t=1&si=3&ref=home")
        stays("https://example.org/a?")
        stays("https://example.org/a?b=c%20d&&e")
        stays("https://netflix.com/title/1?s=a&t=b")
        stays("no link here? fbclid=abc")
    }

    @Test
    fun leavesTheTextAroundAsItIs() {
        becomes("Guarda (https://a.it/b) e https://c.it/?d=1!", "Guarda (https://a.it/b?fbclid=1) e https://c.it/?d=1&utm_id=2!")
        becomes("www.a.it/b.\nciao", "www.a.it/b?igshid=1.\nciao")
    }
}
