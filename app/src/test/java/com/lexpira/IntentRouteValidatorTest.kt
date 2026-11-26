package com.lexpira

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IntentRouteValidatorTest {

    @Test
    fun `validateNavigateRoute accepts allowlisted routes and rejects arbitrary or malformed routes`() {
        assertEquals(Routes.VOCABULARY, IntentRouteValidator.validateNavigateRoute("vocabulary"))
        assertEquals(Routes.LIBRARY, IntentRouteValidator.validateNavigateRoute("library"))
        assertEquals(
            "reader/doc-123_abc?page=4&captureId=cap-9",
            IntentRouteValidator.validateNavigateRoute("reader/doc-123_abc?page=4&captureId=cap-9"),
        )
        assertEquals(
            "study_session?deckId=deck_1&resume=false",
            IntentRouteValidator.validateNavigateRoute("study_session?deckId=deck_1&resume=false"),
        )

        // Rejected: unknown routes, traversal, control characters, invalid doc IDs
        assertNull(IntentRouteValidator.validateNavigateRoute(null))
        assertNull(IntentRouteValidator.validateNavigateRoute(""))
        assertNull(IntentRouteValidator.validateNavigateRoute("evil_internal_route"))
        assertNull(IntentRouteValidator.validateNavigateRoute("reader/../../etc/passwd"))
        assertNull(IntentRouteValidator.validateNavigateRoute("reader/doc with spaces?page=1"))
        assertNull(IntentRouteValidator.validateNavigateRoute("vocabulary\nmalicious"))
        assertNull(IntentRouteValidator.validateNavigateRoute("card_editor/secret-id"))
    }

    @Test
    fun `parseTomevoDocDeepLink validates document IDs and clamps page numbers`() {
        assertEquals(
            "reader/paper_2026-01?page=11&captureId=",
            IntentRouteValidator.parseTomevoDocDeepLink(Uri.parse("tomevo://doc/paper_2026-01#page=12")),
        )
        assertEquals(
            "reader/paper_2026-01?page=0&captureId=",
            IntentRouteValidator.parseTomevoDocDeepLink(Uri.parse("tomevo://doc/paper_2026-01?page=0")),
        )
        assertNull(IntentRouteValidator.parseTomevoDocDeepLink(Uri.parse("tomevo://doc/..#page=1")))
        assertNull(IntentRouteValidator.parseTomevoDocDeepLink(Uri.parse("tomevo://other/paper_1")))
        assertNull(IntentRouteValidator.parseTomevoDocDeepLink(Uri.parse("https://evil.example/doc/paper_1")))
    }

    @Test
    fun `isSafeExternalDocumentUri permits content URIs and blocks app-private file paths`() {
        assertTrue(
            IntentRouteValidator.isSafeExternalDocumentUri(
                Uri.parse("content://com.android.externalstorage.documents/document/primary%3Apaper.pdf"),
                "/data/user/0/com.tomevo.app",
            ),
        )
        assertFalse(
            IntentRouteValidator.isSafeExternalDocumentUri(
                Uri.parse("file:///data/data/com.tomevo.app/databases/lexpira.db"),
                "/data/user/0/com.tomevo.app",
            ),
        )
        assertFalse(
            IntentRouteValidator.isSafeExternalDocumentUri(
                Uri.parse("file:///data/user/0/com.tomevo.app/files/datastore/credentials.preferences_pb"),
                "/data/user/0/com.tomevo.app",
            ),
        )
        assertFalse(
            IntentRouteValidator.isSafeExternalDocumentUri(
                Uri.parse("file:///proc/self/environ"),
                "/data/user/0/com.tomevo.app",
            ),
        )
        assertFalse(
            IntentRouteValidator.isSafeExternalDocumentUri(
                Uri.parse("javascript:alert(1)"),
                "/data/user/0/com.tomevo.app",
            ),
        )
    }
}
