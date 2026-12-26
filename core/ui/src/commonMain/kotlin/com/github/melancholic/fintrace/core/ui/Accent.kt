package com.github.melancholic.fintrace.core.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import kotlin.math.abs

@Immutable
class Accent(
    val light: Tone,
    val dark: Tone
) {
    // The colour itself, and the pale fill it is read on.
    @Immutable
    class Tone(
        val strong: Color,
        val tint: Color
    )
}

fun accentOf(workspace: WorkspaceId): Accent = accentOf(workspace.value)

// The web UI's hash over its palette, so a thing has one colour everywhere.
fun accentOf(id: String): Accent = ACCENTS[abs(id.fold(0) { hash, char -> hash * 31 + char.code } % ACCENTS.size)]

private fun accent(
    strong: Long,
    tint: Long,
    darkStrong: Long,
    darkTint: Long
) = Accent(
    light = Accent.Tone(opaque(strong), opaque(tint)),
    dark = Accent.Tone(opaque(darkStrong), opaque(darkTint)),
)

private fun opaque(rgb: Long) = Color(0xFF000000 or rgb)

// The web's `src/lib/accent.ts`, in its order. Dark: the hue in OKLCH at lightness 0.78, 0.70 for the last 16, chroma
// at most 0.13; the tint at lightness 0.22, chroma 0.03.
internal val ACCENTS = listOf(
    accent(0x3966CF, 0xE6F1FF, 0x93B7FF, 0x131A29),
    accent(0x8A6605, 0xF9EFDC, 0xD8B162, 0x211909),
    accent(0xB73B78, 0xFFE8F1, 0xF893BD, 0x26151C),
    accent(0x067B65, 0xE0F6EF, 0x6ECCB3, 0x091F1A),
    accent(0x8E4EBB, 0xF6EBFF, 0xD0A0F6, 0x1F1725),
    accent(0x4F7700, 0xEAF4DF, 0x9DC86B, 0x161D0E),
    accent(0xBD4009, 0xFFEAE2, 0xFE9978, 0x271610),
    accent(0x03768F, 0xE0F4FB, 0x6CC6E1, 0x081E24),
    accent(0x6C5ACC, 0xEEEEFF, 0xB2ACFF, 0x191828),
    accent(0x746F04, 0xF2F2DD, 0xC0BC63, 0x1C1C0A),
    accent(0xBF394D, 0xFFE9E9, 0xFF949B, 0x271516),
    accent(0x06797B, 0xE0F5F5, 0x6DC9CA, 0x071F1F),
    accent(0xA7439D, 0xFDE9F9, 0xE897DD, 0x231521),
    accent(0x067D3D, 0xE2F6E6, 0x73CF8D, 0x101F13),
    accent(0xA05A01, 0xFFECDC, 0xF0A460, 0x25170C),
    accent(0x0671AA, 0xDFF3FF, 0x6AC1FE, 0x0D1C27),
    accent(0x1B43A9, 0xE6F1FF, 0x759CEF, 0x131A29),
    accent(0x624804, 0xF7EFE1, 0xB79A60, 0x211909),
    accent(0x900E57, 0xFFE8F1, 0xDC7AA4, 0x26151C),
    accent(0x045747, 0xE4F5EF, 0x69AE9B, 0x091F1A),
    accent(0x6C2A96, 0xF6EBFF, 0xB687DC, 0x1F1725),
    accent(0x385502, 0xEAF4E1, 0x8AAC61, 0x161D0E),
    accent(0x892B01, 0xFFEAE2, 0xE2805F, 0x271610),
    accent(0x005365, 0xE3F3F9, 0x67AABE, 0x081E24),
    accent(0x4E37A7, 0xEEEEFF, 0x9891EB, 0x191828),
    accent(0x524E01, 0xF2F1E1, 0xA5A260, 0x1C1B0A),
    accent(0x98062E, 0xFFE9E9, 0xE37A82, 0x271516),
    accent(0x065557, 0xE4F4F4, 0x6AACAD, 0x071F1F),
    accent(0x821D7A, 0xFDE9F9, 0xCD7FC3, 0x231521),
    accent(0x005929, 0xE4F6E7, 0x68B27C, 0x101F13),
    accent(0x733F00, 0xFDEDE0, 0xCB905D, 0x25170C),
    accent(0x04517B, 0xE3F3FF, 0x65A6D5, 0x0D1C27),
)
