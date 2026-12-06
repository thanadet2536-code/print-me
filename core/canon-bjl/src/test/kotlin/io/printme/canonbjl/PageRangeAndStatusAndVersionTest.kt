// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageRangeAndStatusAndVersionTest {

    @Test
    fun pageRangeParsesAllRangesAndSingles() {
        assertEquals(listOf(0, 1, 2, 3, 4), PageRangeParser.parse("", 5))
        assertEquals(listOf(0, 1, 2, 4), PageRangeParser.parse("1-3, 5", 6))
        assertEquals(listOf(1, 2, 3), PageRangeParser.parse("4-2, 2", 5))
    }

    @Test
    fun ivecStatusFeedReassemblesFragmentedXmlAndDetectsPaperOut() {
        val feed = IvecStatusFeed()
        val xml = """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="http://www.canon.com/ns/cmd/2008/07/common/" xmlns:vcn="http://www.canon.com/ns/cmd/2008/07/canon/"><ivec:contents><ivec:operation>GetStatusResponse</ivec:operation><ivec:param_set servicetype="print"><ivec:response>OK</ivec:response><ivec:state>AttentionRequired</ivec:state><vcn:support_code>1000</vcn:support_code></ivec:param_set></ivec:contents></cmd>"""
        val bytes = xml.toByteArray()
        assertTrue(feed.feed(bytes.copyOfRange(0, 45)).isEmpty())
        val parsed = feed.feed(bytes.copyOfRange(45, bytes.size))
        assertEquals(1, parsed.size)
        assertTrue(parsed[0].isPaperOut)
        assertTrue(parsed[0].isError)
        assertEquals("1000", parsed[0].supportCode)
    }

    @Test
    fun versionComparatorHandlesTagsAndPrereleases() {
        assertTrue(VersionComparator.isNewer("v0.2.0", "0.1.0"))
        assertTrue(VersionComparator.isNewer("v0.1.1", "0.1.0"))
        assertTrue(VersionComparator.isNewer("v1.0.0", "0.9.9"))
        assertFalse(VersionComparator.isNewer("v0.1.0", "0.1.0"))
        assertFalse(VersionComparator.isNewer("v0.2.0-beta.1", "0.2.0"))
        assertTrue(VersionComparator.isNewer("v0.2.0", "0.2.0-beta.1"))
    }

    @Test
    fun versionComparatorStripsFlavorSuffixesWhilePreservingPrereleases() {
        assertEquals(
            VersionComparator.SemVer(0, 2, 0, isPrerelease = false),
            VersionComparator.parse("0.2.0-github"),
        )
        assertEquals(
            VersionComparator.SemVer(0, 2, 0, isPrerelease = false),
            VersionComparator.parse("0.2.0-github-debug"),
        )
        assertEquals(
            VersionComparator.SemVer(0, 2, 0, isPrerelease = false),
            VersionComparator.parse("v0.2.0-OFFLINE-DEBUG"),
        )
        assertEquals(
            VersionComparator.SemVer(0, 2, 0, isPrerelease = true),
            VersionComparator.parse("0.2.0-beta1"),
        )
        assertEquals(
            VersionComparator.SemVer(0, 2, 0, isPrerelease = true),
            VersionComparator.parse("0.2.0-beta.1-github"),
        )
        assertFalse(VersionComparator.isNewer("v0.2.0", "0.2.0-github"))
        assertFalse(VersionComparator.isNewer("v0.2.0", "0.2.0-github-debug"))
        assertTrue(VersionComparator.isNewer("v0.2.1", "0.2.0-github"))
        assertTrue(VersionComparator.isNewer("v0.2.0", "0.2.0-beta1"))
    }
}
