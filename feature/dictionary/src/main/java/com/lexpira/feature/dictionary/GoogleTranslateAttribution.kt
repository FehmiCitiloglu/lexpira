package com.lexpira.feature.dictionary

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

/** Official, unmodified Google Translate badge on its approved light background. */
@Composable
fun GoogleTranslateAttribution() {
    val uri = LocalUriHandler.current
    Image(painterResource(R.drawable.google_translate_attribution), "Powered by Google Translate",
        Modifier.background(Color.White).clickable { uri.openUri("https://translate.google.com/") }
            .padding(6.dp).width(180.dp).height(26.dp))
}
