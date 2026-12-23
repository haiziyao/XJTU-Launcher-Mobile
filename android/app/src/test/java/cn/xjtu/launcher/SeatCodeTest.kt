package cn.xjtu.launcher

import cn.xjtu.launcher.data.*
import org.junit.Assert.*
import org.junit.Test

class SeatCodeTest {
    private val base = "http://rg.lib.xjtu.edu.cn:8086/qavail/"
    @Test fun preservesRoomAndZeros() {
        val link = base + "?seat=007&sp=west"
        assertEquals(SeatCode("west", "007"), SeatCode.parse(link))
        assertEquals(SeatCode("east", "007"), SeatCode.parse(base + "?sp=east&seat=007"))
    }

    @Test fun rejectsOtherOriginsAndAmbiguousOrActionLinks() {
        val query = "?seat=007&sp=west"
        for (link in listOf(
            base.replace("rg.lib", "x.rg.lib") + query, base.replace("qavail", "seat") + query,
            base + query + "#ignored", base + query + "&seat=008", base + "?sp=x&sp=y",
            base + query + "&cancel=1", base + "?sp=..&seat=007", base + "?sp=west&seat=%30"
        )) assertNull(SeatCode.parse(link))
    }
}
