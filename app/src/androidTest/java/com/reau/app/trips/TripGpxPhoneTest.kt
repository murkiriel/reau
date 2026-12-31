package com.reau.app.trips

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

/** GPX files read with the phone's own parser, which is not the one of the computer's tests. */
@RunWith(AndroidJUnit4::class)
class TripGpxPhoneTest {
    private val tracks = ArrayList<TripGpxTrack>()

    private fun read(bytes: ByteArray) = TripGpxReader({ 0 }) { tracks += it }.read(ByteArrayInputStream(bytes))

    private fun points(track: TripGpxTrack) = (0 until track.records.size / TripFormat.RECORD_BYTES)
        .mapNotNull { TripFormat.record(track.records, it * TripFormat.RECORD_BYTES) as? TripPoint }

    private val start = 1_774_105_200_000L

    @Test
    fun oneThatReauWroteIsRead() {
        val seen = TripHiding(emptyList(), 0).of(List(30) { TripPoint(TripKind.MOVE, it * 1_000, 100_000_000 + it * 1_350, 200_000_000, errorM = 5) })!!
        val text = StringBuilder()
        TripGpx(text).run {
            begin()
            track("São João & mar", start, seen)
            end()
        }
        read(text.toString().toByteArray())
        assertEquals(listOf("São João & mar"), tracks.map { it.name })
        assertEquals(30, points(tracks.single()).size)
    }

    @Test
    fun oneOfAnotherAppIsReadInTheEncodingThatItNames() {
        val body = """<gpx version="1.1" creator="other" xmlns="http://www.topografix.com/GPX/1/1"><metadata><name>x</name></metadata><!-- note --><trk><name>Praça</name><trkseg>
            <trkpt lat="10" lon="20"><ele>5</ele><time>2026-03-21T15:00:00Z</time><extensions><a:hr xmlns:a="urn:a">90</a:hr></extensions></trkpt>
            <trkpt lat="10.001" lon="20"><time>2026-03-21T15:00:10.500-00:00</time></trkpt></trkseg></trk></gpx>"""
        read("<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>$body".toByteArray(Charsets.ISO_8859_1))
        assertEquals(listOf("Praça"), tracks.map { it.name })
        assertEquals(10_500, points(tracks.single()).last().tMs)
    }

    @Test
    fun oneThatDeclaresADocumentTypeIsRefused() {
        val text = """<?xml version="1.0"?><!DOCTYPE gpx [<!ENTITY a "aaaaaaaaaa">]><gpx><trk><name>&a;</name></trk></gpx>"""
        assertThrows(Exception::class.java) { read(text.toByteArray()) }
        assertEquals(0, tracks.size)
    }
}
