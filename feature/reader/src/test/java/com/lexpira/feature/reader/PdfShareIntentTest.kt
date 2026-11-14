package com.lexpira.feature.reader

import android.content.Intent
import android.net.Uri
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfShareIntentTest {
    @Test fun `PDF handoff uses only standard Android send with scoped read access`() {
        val uri = Uri.parse("content://com.lexpira.shared-pdfs/pdfs/test.pdf")
        val intent = pdfShareIntent(uri)
        assertEquals(Intent.ACTION_SEND, intent.action); assertEquals("application/pdf", intent.type)
        assertEquals(uri, intent.clipData!!.getItemAt(0).uri)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(0, intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        assertNull(intent.`package`); assertNull(intent.component)
    }
}
