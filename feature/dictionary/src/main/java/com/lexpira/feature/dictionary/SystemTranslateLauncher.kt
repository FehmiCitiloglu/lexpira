package com.lexpira.feature.dictionary

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Launches Android system text-processing / translation panels (e.g., Galaxy AI,
 * Google Translate Tap-to-Translate, DeepL) for a word or short phrase without leaving
 * PDF reading state.
 */
object SystemTranslateLauncher {

    fun launch(
        context: Context,
        text: String,
        chooserTitle: String,
    ): Boolean {
        val clean = text.trim().take(500)
        if (clean.isEmpty()) return false

        val pm = context.packageManager
        val processTextIntent = Intent(Intent.ACTION_PROCESS_TEXT).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_PROCESS_TEXT, clean)
            putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        }
        val chooserFlag = if (context !is Activity) Intent.FLAG_ACTIVITY_NEW_TASK else 0

        if (pm.queryIntentActivities(processTextIntent, 0).isNotEmpty()) {
            return runCatching {
                val chooser = Intent.createChooser(processTextIntent, chooserTitle).apply {
                    addFlags(chooserFlag)
                }
                context.startActivity(chooser)
                true
            }.getOrDefault(false)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val translateIntent = Intent(Intent.ACTION_TRANSLATE).apply {
                putExtra(Intent.EXTRA_TEXT, clean)
            }
            if (translateIntent.resolveActivity(pm) != null) {
                return runCatching {
                    val chooser = Intent.createChooser(translateIntent, chooserTitle).apply {
                        addFlags(chooserFlag)
                    }
                    context.startActivity(chooser)
                    true
                }.getOrDefault(false)
            }
        }
        return false
    }
}
