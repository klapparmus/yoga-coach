package com.yogacoach.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.yogacoach.model.Chapter

// Shared brand, typography, and coaching status color tokens
val SilhouetteNavy = Color(0xFF1E325C)
val AlignedEmerald = Color(0xFF22C55E)
val MisalignedCoral = Color(0xFFEF4444)
val TextPrimary = Color(0xFF1C2434)
val TextSecondary = Color(0xFF4B5563)
val HudDarkGlass = Color(0xCC141E2B)
val WarningAmber = Color(0xFFF59E0B)

@Immutable
data class ChapterPalette(
    val chapter: Chapter,
    val canvas: Color,
    val card: Color,
    val tab: Color,
    val accent: Color,
    val onAccent: Color,
    val outline: Color,
    val textPrimary: Color = TextPrimary,
    val textSecondary: Color = TextSecondary,
    val silhouette: Color = SilhouetteNavy,
)

object ChapterPalettes {
    val Morning = ChapterPalette(
        chapter = Chapter.MORNING,
        canvas = Color(0xFFF4EFE4),
        card = Color(0xFFFAF7F0),
        tab = Color(0xFFEFE7D6),
        accent = Color(0xFFC94A38),
        onAccent = Color(0xFFFFFFFF),
        outline = Color(0xFFD8CEB8),
    )

    val Afternoon = ChapterPalette(
        chapter = Chapter.AFTERNOON,
        canvas = Color(0xFFEBF0E6),
        card = Color(0xFFF6F9F4),
        tab = Color(0xFFC8D3BE),
        accent = Color(0xFF3D6B35),
        onAccent = Color(0xFFFFFFFF),
        outline = Color(0xFFB4C3A8),
    )

    val Evening = ChapterPalette(
        chapter = Chapter.EVENING,
        canvas = Color(0xFFDCE4EA),
        card = Color(0xFFF2F6F9),
        tab = Color(0xFFC5CFD6),
        accent = Color(0xFF2B3E6B),
        onAccent = Color(0xFFFFFFFF),
        outline = Color(0xFFB0BDC7),
    )

    val Detox = ChapterPalette(
        chapter = Chapter.DETOX,
        canvas = Color(0xFFF3E2D8),
        card = Color(0xFFFAF2ED),
        tab = Color(0xFFE5C6B3),
        accent = Color(0xFFC13D2E),
        onAccent = Color(0xFFFFFFFF),
        outline = Color(0xFFD6B39D),
    )

    val Restore = ChapterPalette(
        chapter = Chapter.RESTORE,
        canvas = Color(0xFFEDE1EA),
        card = Color(0xFFF8F2F7),
        tab = Color(0xFFCFAFC6),
        accent = Color(0xFF7A2E5C),
        onAccent = Color(0xFFFFFFFF),
        outline = Color(0xFFC19BB6),
    )

    val all: List<ChapterPalette> = listOf(Morning, Afternoon, Evening, Detox, Restore)

    fun forChapter(chapter: Chapter): ChapterPalette = when (chapter) {
        Chapter.MORNING -> Morning
        Chapter.AFTERNOON -> Afternoon
        Chapter.EVENING -> Evening
        Chapter.DETOX -> Detox
        Chapter.RESTORE -> Restore
    }
}

fun Chapter.palette(): ChapterPalette = ChapterPalettes.forChapter(this)
