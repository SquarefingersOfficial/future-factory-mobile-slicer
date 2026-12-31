package de.crysxd.pocketknife.settings.schema

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CodecTest {
    private val num = Scalar(type = OrcaType.Float, default = Value.Num(1.0))

    private fun roundTrip(codec: Codec, raws: List<String>) {
        raws.forEach { raw ->
            assertEquals(expected = raw, actual = codec.encode(value = codec.decode(raw), previousRaw = raw), message = "raw '$raw'")
        }
    }

    @Test
    fun `AC19 Scalar round trip keeps raw text`() {
        roundTrip(num, listOf("0.20", "200", "200.0", "-1", "0.1", "1e3", " 5", "nil", "abc"))
        roundTrip(Scalar(type = OrcaType.Int, default = Value.Num(0.0)), listOf("3", "0", "2.5", "x"))
        roundTrip(Scalar(type = OrcaType.Bool, default = Value.Flag(false)), listOf("1", "0", "true"))
        roundTrip(Scalar(type = OrcaType.Enum, default = Value.Choice("a")), listOf("marlin", "klipper", ""))
        roundTrip(Scalar(type = OrcaType.String, default = Value.Text("")), listOf("", "a,b", "\"x\\ny\""))
    }

    @Test
    fun `AC19 String scalar shows real newlines and stores them escaped`() {
        val codec = Scalar(type = OrcaType.String, default = Value.Text(""))
        assertEquals(Value.Text("G28\nG29"), codec.decode("G28\\nG29"))
        assertEquals("G28\\nG29", codec.encode(value = Value.Text("G28\nG29"), previousRaw = "G28"))
    }

    @Test
    fun `AC19 Scalar decodes by Orca type`() {
        assertEquals(Value.Num(0.2), num.decode("0.20"))
        assertEquals(Value.Opaque("nil"), num.decode("nil"))
        assertEquals(Value.Flag(true), Scalar(type = OrcaType.Bool, default = Value.Flag(false)).decode("1"))
        assertEquals(Value.Opaque("2.5"), Scalar(type = OrcaType.Int, default = Value.Num(0.0)).decode("2.5"))
    }

    @Test
    fun `AC19 Scalar encode writes without number noise`() {
        assertEquals("200", num.encode(value = Value.Num(200.0), previousRaw = "100"))
        assertEquals("0.3", num.encode(value = Value.Num(0.1 + 0.2), previousRaw = "1"))
        assertEquals("0.0001", num.encode(value = Value.Num(0.0001), previousRaw = null))
        assertEquals("-0.5", num.encode(value = Value.Num(-0.5), previousRaw = null))
        assertEquals("0", num.encode(value = Value.Num(-0.0000001), previousRaw = null))
        assertEquals("1", Scalar(type = OrcaType.Bool, default = Value.Flag(false)).encode(value = Value.Flag(true), previousRaw = "0"))
    }

    @Test
    fun `AC19 Opaque encode returns raw unchanged`() {
        listOf(num, RectPart(RectSide.Width), Percent(), FloatOrPercent(ratioOver = null), AreaList(), ColourHex())
            .forEach { codec ->
                assertEquals("zz", codec.encode(value = Value.Opaque("zz"), previousRaw = "other"))
            }
    }

    @Test
    fun `AC19 Opaque vector item replaces only its own item`() {
        assertEquals("other,zz", VectorItem(index = 1, inner = num).encode(value = Value.Opaque("zz"), previousRaw = "other,3"))
    }

    @Test
    fun `AC19 VectorItem round trip keeps silent value`() {
        val item0 = VectorItem(index = 0, inner = num)
        val item1 = VectorItem(index = 1, inner = num)
        roundTrip(item0, listOf("500,200", "500", "500.0,200.00", "nil,5", "500,nil"))
        roundTrip(item1, listOf("500,200", "500,200.50", "1,2,3,4"))
        roundTrip(VectorItem(index = 0, inner = Percent()), listOf("70%", "70%,80%", "nil,70%"))
        roundTrip(VectorItem(index = 0, inner = FloatOrPercent(ratioOver = "outer_wall_acceleration")), listOf("50%,1000", "500"))
        roundTrip(VectorItem(index = 1, inner = Scalar(type = OrcaType.Bool, default = Value.Flag(false))), listOf("1,0", "0,1"))
    }

    @Test
    fun `VectorItem index 0 edit leaves index 1`() {
        val item0 = VectorItem(index = 0, inner = num)
        assertEquals("600,200", item0.encode(value = Value.Num(600.0), previousRaw = "500,200"))
        assertEquals(Value.Num(200.0), VectorItem(index = 1, inner = num).decode("500,200"))
        assertEquals("500,300.5", VectorItem(index = 1, inner = num).encode(value = Value.Num(300.5), previousRaw = "500,200"))
        assertEquals("600,200.00", item0.encode(value = Value.Num(600.0), previousRaw = "500,200.00"))
    }

    @Test
    fun `variant vector with fill reads item 0 and an edit writes every item`() {
        val fill = VectorItem(index = 0, inner = num, fill = true)
        assertEquals(Value.Num(100.0), fill.decode("100,50,50"))
        assertEquals("200,200,200", fill.encode(value = Value.Num(200.0), previousRaw = "100,50,50"))
        assertEquals("200", fill.encode(value = Value.Num(200.0), previousRaw = "100"))
        assertEquals("200", fill.encode(value = Value.Num(200.0), previousRaw = null))
        assertEquals("200", fill.encode(value = Value.Num(200.0), previousRaw = ""))
        // Unchanged value keeps the stored text, even when the other items differ (no silent rewrite).
        assertEquals("100.0,50,50", fill.encode(value = Value.Num(100.0), previousRaw = "100.0,50,50"))
        // An Opaque item (nil) is passed through, never filled.
        assertEquals("nil,5", fill.encode(value = fill.decode("nil,5"), previousRaw = "nil,5"))
        assertEquals(Value.Opaque("nil"), fill.decode("nil,5"))
        roundTrip(fill, listOf("500,200", "500", "500.0,200.00", "nil,5", "500,nil"))
    }

    @Test
    fun `variant vector fill works under Percent FloatOrPercent and Bool items`() {
        val bools = VectorItem(index = 0, inner = Scalar(type = OrcaType.Bools, default = Value.Flag(false)), fill = true)
        assertEquals("0,0,0", bools.encode(value = Value.Flag(false), previousRaw = "1,1,1"))
        val fop = VectorItem(index = 0, inner = FloatOrPercent(ratioOver = "outer_wall_acceleration"), fill = true)
        assertEquals("50%,50%", fop.encode(value = Value.Measure(v = 50.0, percent = true), previousRaw = "1000,1000"))
        assertEquals("800,800,800", fop.encode(value = Value.Measure(v = 800.0, percent = false), previousRaw = "50%,50%,50%"))
        assertEquals(Value.Measure(v = 50.0, percent = true), fop.decode("50%,1000"))
        val pct = VectorItem(index = 0, inner = Percent(), fill = true)
        assertEquals("80%,80%", pct.encode(value = Value.Measure(v = 80.0, percent = true), previousRaw = "70%,70%"))
    }

    @Test
    fun `VectorItem pads short vector and handles missing key`() {
        val item1 = VectorItem(index = 1, inner = num)
        assertEquals("500,9", item1.encode(value = Value.Num(9.0), previousRaw = "500"))
        assertEquals("9", VectorItem(index = 0, inner = num).encode(value = Value.Num(9.0), previousRaw = null))
        assertEquals(Value.Num(1.0), item1.decode("500")) // index past the end: inner default
    }

    @Test
    fun `AC19 RectPart round trip keeps printable area`() {
        val raws = listOf("0x0,200x0,200x200,0x200", "0x0,300x0,300x300,0x300", "-10x-5,190x-5,190x195,-10x195", "0x0,220.5x0,220.5x220,0x220")
        RectSide.entries.forEach { roundTrip(RectPart(it), raws) }
    }

    @Test
    fun `AC19 RectPart non rectangular shape is Opaque`() {
        val round = "0x0,100x0,150x50,100x100,0x100"
        val triangle = "0x0,200x0,100x200"
        val rotated = "0x0,200x10,200x210,0x200"
        listOf(round, triangle, rotated, "").forEach { raw ->
            assertEquals(Value.Opaque(raw), RectPart(RectSide.Width).decode(raw))
            assertEquals(raw, RectPart(RectSide.Width).encode(value = Value.Num(300.0), previousRaw = raw))
        }
        roundTrip(RectPart(RectSide.Depth), listOf(round, triangle, rotated))
    }

    @Test
    fun `RectPart Width edit leaves origin and depth`() {
        val raw = "5x6,205x6,205x106,5x106"
        assertEquals(Value.Num(200.0), RectPart(RectSide.Width).decode(raw))
        assertEquals(Value.Num(100.0), RectPart(RectSide.Depth).decode(raw))
        assertEquals(Value.Num(5.0), RectPart(RectSide.X).decode(raw))
        assertEquals(Value.Num(6.0), RectPart(RectSide.Y).decode(raw))
        val wider = RectPart(RectSide.Width).encode(value = Value.Num(250.0), previousRaw = raw)
        assertEquals("5x6,255x6,255x106,5x106", wider)
        assertEquals("7x6,257x6,257x106,7x106", RectPart(RectSide.X).encode(value = Value.Num(7.0), previousRaw = wider))
        assertEquals("5x6,205x6,205x206,5x206", RectPart(RectSide.Depth).encode(value = Value.Num(200.0), previousRaw = raw))
    }

    @Test
    fun `AC19 Percent round trip`() {
        roundTrip(Percent(), listOf("70%", "100%", "0%", "12.5%", "nil", "70"))
        assertEquals(Value.Measure(v = 70.0, percent = true), Percent().decode("70%"))
        assertEquals("80%", Percent().encode(value = Value.Measure(v = 80.0, percent = true), previousRaw = "70%"))
    }

    @Test
    fun `AC19 FloatOrPercent round trip keeps mm and percent`() {
        val codec = FloatOrPercent(ratioOver = "nozzle_diameter")
        roundTrip(codec, listOf("0.42", "0.4", "105%", "100%", "0", "nil", "0.420"))
        assertEquals(Value.Measure(v = 0.42, percent = false), codec.decode("0.42"))
        assertEquals(Value.Measure(v = 105.0, percent = true), codec.decode("105%"))
        assertEquals("110%", codec.encode(value = Value.Measure(v = 110.0, percent = true), previousRaw = "0.42"))
        assertEquals("0.45", codec.encode(value = Value.Measure(v = 0.45, percent = false), previousRaw = "105%"))
    }

    @Test
    fun `AC19 AreaList round trip`() {
        val codec = AreaList()
        roundTrip(codec, listOf("0x0", "", "0x0,18x0,18x28,0x28", "246x0,256x0,256x20,246x20,0x0,10x0,10x10,0x10"))
        assertEquals(Value.Rects(listOf(Rect(x = 0.0, y = 0.0, w = 18.0, d = 28.0))), codec.decode("0x0,18x0,18x28,0x28"))
        assertEquals(Value.Rects(emptyList()), codec.decode("0x0"))
    }

    @Test
    fun `AC19 AreaList non rect group is Opaque and edits write corners`() {
        val codec = AreaList()
        val odd = "0x0,255x0,255x255,0x255,0x0,2x2,2x253,253x253,253x2,2x2"
        assertEquals(Value.Opaque(odd), codec.decode(odd))
        roundTrip(codec, listOf(odd))
        val added = codec.encode(value = Value.Rects(listOf(Rect(x = 1.0, y = 2.0, w = 3.0, d = 4.0))), previousRaw = "0x0")
        assertEquals("1x2,4x2,4x6,1x6", added)
        assertEquals("0x0", codec.encode(value = Value.Rects(emptyList()), previousRaw = added))
    }

    @Test
    fun `AC19 Enum round trip and unknown id is Opaque`() {
        val codec = EnumPick(values = setOf("marlin", "klipper"), default = Value.Choice("marlin"))
        roundTrip(codec, listOf("marlin", "klipper", "futureflavor", ""))
        assertEquals(Value.Choice("klipper"), codec.decode("klipper"))
        assertEquals(Value.Opaque("futureflavor"), codec.decode("futureflavor"))
        assertEquals("klipper", codec.encode(value = Value.Choice("klipper"), previousRaw = "marlin"))
    }

    @Test
    fun `AC19 Auto sentinel round trip`() {
        val auto = Auto(sentinel = -1.0, inner = VectorItem(index = 0, inner = Scalar(type = OrcaType.Int, default = Value.Num(-1.0))))
        roundTrip(auto, listOf("-1", "-1,-1", "35", "0"))
        assertTrue(auto.isAuto(auto.decode("-1")))
        assertTrue(!auto.isAuto(auto.decode("35")))
        assertEquals("-1", auto.encode(value = auto.autoValue(), previousRaw = "35"))
        assertEquals("-1,20", auto.encode(value = auto.autoValue(), previousRaw = "35,20"))
    }

    @Test
    fun `AC19 ColourHex round trip`() {
        val codec = ColourHex()
        roundTrip(codec, listOf("#F2754E", "#f2754e", "#00000080", "", "red", "#12"))
        assertEquals(Value.Text("#F2754E"), codec.decode("#F2754E"))
        assertEquals(Value.Opaque("red"), codec.decode("red"))
        assertEquals("#ABCDEF", codec.encode(value = Value.Text("#abcdef"), previousRaw = "#F2754E"))
    }

    @Test
    fun `decode of missing key returns the codec default`() {
        assertEquals(Value.Num(1.0), num.decode(null))
        assertEquals(Value.Num(1.0), VectorItem(index = 1, inner = num).decode(null))
        assertEquals(Value.Num(7.0), RectPart(RectSide.Width, default = Value.Num(7.0)).decode(null))
        assertEquals(Value.Measure(v = 5.0, percent = true), Percent(default = Value.Measure(v = 5.0, percent = true)).decode(null))
        assertEquals(Value.Measure(v = 0.4, percent = false), FloatOrPercent(ratioOver = null, default = Value.Measure(v = 0.4, percent = false)).decode(null))
        assertEquals(Value.Rects(emptyList()), AreaList().decode(null))
        assertEquals(Value.Choice("marlin"), EnumPick(values = setOf("marlin"), default = Value.Choice("marlin")).decode(null))
        assertEquals(Value.Num(-1.0), Auto(sentinel = -1.0, inner = Scalar(type = OrcaType.Int, default = Value.Num(-1.0))).decode(null))
        assertEquals(Value.Text(""), ColourHex().decode(null))
    }

    @Test
    fun `encode from missing previous raw builds a fresh value`() {
        assertEquals("0x0,300x0,300x200,0x200", RectPart(RectSide.Width).encode(value = Value.Num(300.0), previousRaw = null))
        assertEquals("0.2", num.encode(value = Value.Num(0.2), previousRaw = null))
    }

    @Test
    fun `fill transfer makes every item equal even when item 0 already holds the value`() {
        val fill = VectorItem(index = 0, inner = num, fill = true)
        // "100,60" + a changed value 100 must not stay "100,60": a transfer fills every item.
        assertEquals("100,100", fill.encodeAll(value = Value.Num(100.0), previousRaw = "100,60"))
        // The element count of the target's vector is kept; an unknown vector gets one item.
        assertEquals("7,7,7", fill.encodeAll(value = Value.Num(7.0), previousRaw = "1,2,3"))
        assertEquals("7", fill.encodeAll(value = Value.Num(7.0), previousRaw = null))
    }
}
