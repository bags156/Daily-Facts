package io.github.bags156.dailyfacts.food

import org.junit.Assert.assertEquals
import org.junit.Test

class BarcodesTest {
    @Test
    fun expandsUpcE() {
        assertEquals("012345000065", Barcodes.normalize("01234565"))
        assertEquals("042100005264", Barcodes.upcEtoA("04252614"))
    }

    @Test
    fun keepsEan13AndUpcA() {
        assertEquals("0049000028911", Barcodes.normalize("0049000028911"))
        assertEquals("049000028911", Barcodes.normalize(" 049000-028911 "))
    }
}
