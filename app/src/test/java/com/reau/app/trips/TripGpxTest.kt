package com.reau.app.trips

import java.io.StringReader
import java.math.BigDecimal
import java.time.Instant
import java.util.Locale
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.stream.StreamSource
import javax.xml.validation.SchemaFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xml.sax.SAXException

/** A trip as a GPX file: valid by the schema of GPX 1.1, in UTC, cut where nobody saw the way, with nothing that the trip does not have. */
class TripGpxTest {
    private fun point(s: Int, north: Int, kind: TripKind = TripKind.MOVE, halfM: Int? = null, lonE7: Int = 200_000_000) =
        TripPoint(kind, s * 1_000, 100_000_000 + north * 90, lonE7, 1_500, halfM)

    private fun seen(points: List<TripPoint>) = TripSeen(listOf(points), TripSum().apply { points.forEach(::add) }.totals)

    private fun write(vararg tracks: Triple<String, Long, TripSeen>): String = StringBuilder().also { out ->
        // The heights as they are: what the sea level takes off them has its own test.
        with(TripGpx(out, TripGeoid.NONE)) {
            begin()
            for ((name, startMs, seen) in tracks) track(name, startMs, seen)
            end()
        }
    }.toString()

    private fun write(points: List<TripPoint>, name: String = "Ride") = write(Triple(name, START_MS, seen(points)))

    private fun parsed(xml: String): Element =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(InputSource(StringReader(xml))).documentElement

    private fun Element.children(name: String? = null) =
        (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>().filter { name == null || it.localName == name }

    private fun assertValid(xml: String) {
        SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI).newSchema(StreamSource(StringReader(SCHEMA))).newValidator().validate(StreamSource(StringReader(xml)))
    }

    private val tunnel = listOf(point(0, 0, halfM = 201), point(1, 15), point(2, 30, halfM = -3), point(200, 3_000), point(201, 3_015), point(202, 3_030, TripKind.STOP), point(900, 3_030), point(901, 3_045))

    @Test
    fun `it is valid by the schema, which does find an element out of its place`() {
        val xml = write(tunnel)
        assertValid(xml)
        for ((right, wrong) in listOf("<ele>100.5</ele><time>" to "<time>", "<name>Ride</name>" to "", " lat=" to " latitude=", "version=\"1.1\"" to "version=\"1.0\"")) assertTrue(right, right in xml && wrong != right)
        val time = Regex("<ele>([^<]*)</ele>(<time>[^<]*</time>)")
        assertThrows("the time before the height", SAXException::class.java) { assertValid(xml.replace(time, "$2<ele>$1</ele>")) }
        assertThrows("the source before the name", SAXException::class.java) { assertValid(xml.replace(Regex("(<name>.*</name>)\\s+(<src>.*</src>)"), "$2$1")) }
        assertThrows("a point that is not on Earth", SAXException::class.java) { assertValid(xml.replace("lon=\"20.", "lon=\"180.")) }
    }

    @Test
    fun `the heights are over the sea level, as GPX has them, and the file says so`() {
        val out = StringBuilder()
        TripGpx(out).apply {
            begin()
            track("Ride", START_MS, seen(tunnel))
            end()
        }
        val xml = out.toString()
        assertValid(xml)
        assertTrue("<src>Phone GPS; heights over mean sea level (EGM96)</src>" in xml)
        val track = parsed(xml).children().single().children("trkseg").flatMap { it.children() }
        val said = track.map { point -> point.children("ele").singleOrNull()?.textContent?.toFloat() }
        assertEquals(tunnel.map { point -> TripGeoid.phone.seaLevel(point) == null }, said.map { it == null })
        for ((point, ele) in tunnel.zip(said)) if (ele != null) assertEquals(TripGeoid.phone.seaLevel(point)!!, ele, 0.051f)
        assertTrue("here the sea is not at the ellipsoid", kotlin.math.abs(said.first()!! - 100.5f) > 1f)
    }

    @Test
    fun `a segment is a way that was seen, and a stop does not cut it`() {
        val track = parsed(write(tunnel)).children().single()
        assertEquals("trk", track.localName)
        assertEquals(listOf("name", "src", "trkseg", "trkseg"), track.children().map { it.localName })
        assertEquals(listOf(3, 5), track.children("trkseg").map { it.children("trkpt").size })
        val parts = TripSeen(listOf(tunnel.take(2), tunnel.takeLast(2)), TripTotals())
        assertEquals("nor are two parts one", listOf(2, 2), parsed(write(Triple("", START_MS, parts))).children().single().children("trkseg").map { it.children().size })
    }

    @Test
    fun `each point has its place to the last digit, its time in UTC, and a height only when the phone said one`() {
        val points = parsed(write(tunnel)).children().single().children("trkseg").flatMap { it.children() }
        assertEquals(tunnel.map { it.latE7 to it.lonE7 }, points.map { e7(it.getAttribute("lat")) to e7(it.getAttribute("lon")) })
        assertEquals(tunnel.map { Instant.ofEpochMilli(START_MS + it.tMs) }, points.map { Instant.parse(it.children("time").single().textContent) })
        assertEquals("2026-03-21T15:00:01.500Z", points[1].children("time").single().textContent)
        assertEquals(listOf("100.5", null, "-1.5"), points.take(3).map { it.children("ele").singleOrNull()?.textContent })
        assertEquals(setOf(listOf("ele", "time"), listOf("time")), points.map { p -> p.children().map { it.localName } }.toSet())
        assertTrue("and nothing more", points.all { it.attributes.length == 2 })
    }

    private fun e7(degrees: String): Int = BigDecimal(degrees).movePointRight(7).intValueExact()

    @Test
    fun `any place on Earth is one that GPX has`() {
        val places = listOf(-900_000_000 to -1_800_000_000, 900_000_000 to 1_800_000_000, 0 to 0, -1 to 1, 123 to -1_799_999_999)
        val xml = write(places.mapIndexed { i, (lat, lon) -> TripPoint(TripKind.MOVE, i * 1_000, lat, lon) })
        assertValid(xml)
        val read = parsed(xml).children().single().children("trkseg").flatMap { it.children() }.map { e7(it.getAttribute("lat")) to e7(it.getAttribute("lon")) }
        assertEquals("180 degrees have two names, and one is not allowed", places.map { (lat, lon) -> lat to if (lon == 1_800_000_000) -1_800_000_000 else lon }, read)
    }

    @Test
    fun `the numbers are the same whatever the language of the phone`() {
        val before = Locale.getDefault()
        val plain = write(tunnel)
        try {
            for (tag in listOf("pt-BR", "ar-EG", "fa-IR", "hi-IN-u-nu-deva", "th-TH-u-nu-thai")) {
                Locale.setDefault(Locale.forLanguageTag(tag))
                assertEquals(tag, plain, write(tunnel))
            }
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `whatever the rider called it, the file is whole and says the same`() {
        for (name in listOf("Serra & mar <1> \"já\" 'ok'", "\uD83C\uDFCD\uFE0F Estrada", "]]>", "한국 ไทย हिन्दी", "")) {
            val xml = write(tunnel, name)
            assertValid(xml)
            assertEquals(name, parsed(xml).children().single().children("name").single().textContent)
        }
        for ((name, left) in listOf("a\u0000b\u0008c" to "abc", "cut \uD83C" to "cut ", "\uDFCDx" to "x", "two\nlines\tand" to "two lines and", "\uFFFE\uFFFF!" to "!")) {
            assertEquals(left, parsed(write(tunnel, name)).children().single().children("name").single().textContent)
        }
    }

    @Test
    fun `it says of the trip nothing else, not REau's own marks nor when it was written`() {
        val xml = write(tunnel)
        assertEquals("the same at any time", xml, write(tunnel))
        for (word in listOf("STOP", "MOVE", "1500", "$START_MS", "metadata", "extensions", "speed")) assertFalse(word, word in xml)
        val root = parsed(xml)
        assertEquals("http://www.topografix.com/GPX/1/1", root.namespaceURI)
        assertEquals(listOf("1.1", "REau"), listOf(root.getAttribute("version"), root.getAttribute("creator")))
    }

    @Test
    fun `more trips than one are tracks of the same file, in the order they are given`() {
        val xml = write(Triple("one", START_MS, seen(tunnel)), Triple("two", START_MS + 86_400_000, seen(tunnel.take(3))))
        assertValid(xml)
        val tracks = parsed(xml).children()
        assertEquals(listOf("one", "two"), tracks.map { it.children("name").single().textContent })
        assertEquals("2026-03-22T15:00:00.500Z", tracks[1].children("trkseg").single().children().first().children("time").single().textContent)
        assertValid(write())
    }

    @Test(timeout = 20_000)
    fun `a day of points is written at once, and none is missing`() {
        val day = List(86_400) { point(it, it * 15, halfM = it % 400) }
        val xml = write(day)
        assertEquals(86_400, Regex("<trkpt ").findAll(xml).count())
        assertTrue("less than 10 MB", xml.length < 10_000_000)
        assertValid(xml)
    }

    private companion object {
        /** Noon in a place three hours behind UTC, and half a second. */
        const val START_MS = 1_774_105_200_500

        /** What the schema of GPX 1.1 (topografix.com/GPX/1/1/gpx.xsd) says of a track: every element that may be in each, in the order that it demands, and the values that a place and a time may have. */
        private val ANY = listOf("name", "cmt", "desc", "src").joinToString("") { "<xsd:element name='$it' type='xsd:string' minOccurs='0'/>" }
        private val SCHEMA = """
            <xsd:schema xmlns='http://www.topografix.com/GPX/1/1' xmlns:xsd='http://www.w3.org/2001/XMLSchema' targetNamespace='http://www.topografix.com/GPX/1/1' elementFormDefault='qualified'>
              <xsd:element name='gpx' type='gpxType'/>
              <xsd:complexType name='gpxType'>
                <xsd:sequence>
                  <xsd:element name='metadata' type='xsd:anyType' minOccurs='0'/>
                  <xsd:element name='wpt' type='wptType' minOccurs='0' maxOccurs='unbounded'/>
                  <xsd:element name='rte' type='xsd:anyType' minOccurs='0' maxOccurs='unbounded'/>
                  <xsd:element name='trk' type='trkType' minOccurs='0' maxOccurs='unbounded'/>
                  <xsd:element name='extensions' type='xsd:anyType' minOccurs='0'/>
                </xsd:sequence>
                <xsd:attribute name='version' type='xsd:string' use='required' fixed='1.1'/>
                <xsd:attribute name='creator' type='xsd:string' use='required'/>
              </xsd:complexType>
              <xsd:complexType name='trkType'>
                <xsd:sequence>
                  $ANY
                  <xsd:element name='link' type='xsd:anyType' minOccurs='0' maxOccurs='unbounded'/>
                  <xsd:element name='number' type='xsd:nonNegativeInteger' minOccurs='0'/>
                  <xsd:element name='type' type='xsd:string' minOccurs='0'/>
                  <xsd:element name='extensions' type='xsd:anyType' minOccurs='0'/>
                  <xsd:element name='trkseg' type='trksegType' minOccurs='0' maxOccurs='unbounded'/>
                </xsd:sequence>
              </xsd:complexType>
              <xsd:complexType name='trksegType'>
                <xsd:sequence>
                  <xsd:element name='trkpt' type='wptType' minOccurs='0' maxOccurs='unbounded'/>
                  <xsd:element name='extensions' type='xsd:anyType' minOccurs='0'/>
                </xsd:sequence>
              </xsd:complexType>
              <xsd:complexType name='wptType'>
                <xsd:sequence>
                  <xsd:element name='ele' type='xsd:decimal' minOccurs='0'/>
                  <xsd:element name='time' type='xsd:dateTime' minOccurs='0'/>
                  <xsd:element name='magvar' type='xsd:decimal' minOccurs='0'/>
                  <xsd:element name='geoidheight' type='xsd:decimal' minOccurs='0'/>
                  $ANY
                </xsd:sequence>
                <xsd:attribute name='lat' use='required'>
                  <xsd:simpleType><xsd:restriction base='xsd:decimal'><xsd:minInclusive value='-90.0'/><xsd:maxInclusive value='90.0'/></xsd:restriction></xsd:simpleType>
                </xsd:attribute>
                <xsd:attribute name='lon' use='required'>
                  <xsd:simpleType><xsd:restriction base='xsd:decimal'><xsd:minInclusive value='-180.0'/><xsd:maxExclusive value='180.0'/></xsd:restriction></xsd:simpleType>
                </xsd:attribute>
              </xsd:complexType>
            </xsd:schema>
        """.trimIndent()
    }
}
