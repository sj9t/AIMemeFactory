package com.aimemefactory.data.rendering

import android.content.Context
import android.graphics.Typeface
import com.aimemefactory.domain.model.MemeFontOption
import java.util.concurrent.ConcurrentHashMap

/**
 * Provides bundled SIL OFL 1.1 fonts (with Devanagari + Latin support) and caches loaded
 * [Typeface] instances for smooth preview & export rendering.
 */
class FontRegistry(
    private val context: Context,
) {
    private val cache = ConcurrentHashMap<String, Typeface>()

    val availableFonts: List<MemeFontOption> = listOf(
        MemeFontOption(
            id = "mukta_extrabold",
            displayName = "Mukta Bold (Hindi + Eng)",
            assetPath = "fonts/Mukta-ExtraBold.ttf",
            supportsDevanagari = true,
            licenseName = "SIL OFL 1.1",
        ),
        MemeFontOption(
            id = "mukta_regular",
            displayName = "Mukta Clean (Hindi + Eng)",
            assetPath = "fonts/Mukta-Regular.ttf",
            supportsDevanagari = true,
            licenseName = "SIL OFL 1.1",
        ),
        MemeFontOption(
            id = "poppins_extrabold",
            displayName = "Poppins Heavy (Hindi + Eng)",
            assetPath = "fonts/Poppins-ExtraBold.ttf",
            supportsDevanagari = true,
            licenseName = "SIL OFL 1.1",
        ),
        MemeFontOption(
            id = "kalam_bold",
            displayName = "Kalam Hand (Hindi + Eng)",
            assetPath = "fonts/Kalam-Bold.ttf",
            supportsDevanagari = true,
            licenseName = "SIL OFL 1.1",
        ),
        MemeFontOption(
            id = "hind_bold",
            displayName = "Hind Bold (Hindi + Eng)",
            assetPath = "fonts/Hind-Bold.ttf",
            supportsDevanagari = true,
            licenseName = "SIL OFL 1.1",
        ),
        MemeFontOption(
            id = "rozha_one",
            displayName = "Rozha Display (Hindi + Eng)",
            assetPath = "fonts/RozhaOne-Regular.ttf",
            supportsDevanagari = true,
            licenseName = "SIL OFL 1.1",
        ),
        MemeFontOption(
            id = "anton_regular",
            displayName = "Anton Meme (Classic Caps)",
            assetPath = "fonts/Anton-Regular.ttf",
            supportsDevanagari = false,
            licenseName = "SIL OFL 1.1",
        ),
        MemeFontOption(
            id = "system_sans_bold",
            displayName = "System Sans Bold",
            assetPath = null,
            supportsDevanagari = true,
            licenseName = "Android System",
        ),
    )

    fun getTypeface(fontId: String): Typeface {
        return cache.getOrPut(fontId) {
            val option = availableFonts.firstOrNull { it.id == fontId }
            val path = option?.assetPath
            if (path != null) {
                runCatching {
                    Typeface.createFromAsset(context.assets, path)
                }.getOrElse {
                    Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
            } else {
                Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
        }
    }
}
