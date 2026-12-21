package com.sawaransh.lilacnotes.core.constant

import android.content.Context
import com.sawaransh.lilacnotes.R

object SupportConst {
    const val TERMS_EFFECTIVE_DATE = "2024/08/10"

    /**
     * Provides a map of supporters categorized by their roles using localized strings.
     */
    fun getSupportersMap(context: Context): Map<String, List<String>> {
        return mapOf(
            context.getString(R.string.donators) to listOf("Axel", "Derei", "UnitTiff", "Carlos", "Ezpnix", "Benoit", "Chuck McKinnon"),
            context.getString(R.string.contributors) to listOf("Shishkevichd", "Lenni-builder", "IllusionMan1212", "wadeack"),
            context.getString(R.string.translators) to listOf("searinminecraft", "Loco1911", "Maell1", "kuragehimekurara1", "Crazy-Unicooorn", "rickdtc", "Mikropsoft", "NicKoehler", "Koamedev", "Oersen", "DRIVER", "wzry2580", "ersen", "DragibusNoir", "TamarindoJuice")
        )
    }
}