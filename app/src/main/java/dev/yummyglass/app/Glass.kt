package dev.yummyglass.app

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight

internal fun Modifier.glass(dark: Boolean, radius: Int): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    val tones = if (dark) listOf(Color(0xFF7583AA).copy(alpha = .21f), Color(0xFF141B2D).copy(alpha = .69f))
        else listOf(Color.White.copy(alpha = .91f), Color(0xFFDAE4F6).copy(alpha = .60f))
    return clip(shape).background(Brush.verticalGradient(tones)).drawWithCache {
        val shader = if (Build.VERSION.SDK_INT >= 33) runCatching {
            RuntimeShader("""
                uniform float2 bounds;
                uniform float dark;
                half4 main(float2 p) {
                    float2 uv = p / max(bounds, float2(1.0));
                    float shine = exp(-12.0 * uv.y) * (0.25 + 0.75 * uv.x);
                    float rim = exp(-26.0 * min(uv.x, 1.0 - uv.x));
                    float a = min(0.25, shine * (0.10 + dark * 0.13) + rim * 0.07);
                    return half4(half3(a), half(a));
                }
            """.trimIndent()).apply {
                setFloatUniform("bounds", size.width, size.height)
                setFloatUniform("dark", if (dark) 1f else 0f)
            }
        }.getOrNull() else null
        val brush = shader?.let { ShaderBrush(it) }
        onDrawWithContent {
            if (brush != null) drawRect(brush)
            drawContent()
        }
    }.border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = if (dark) .43f else .94f),
        Color.White.copy(alpha = .06f), Color.White.copy(alpha = .34f))), shape)
}

@Composable
internal fun GlassDock(dark: Boolean, searching: Boolean, onCatalog: () -> Unit,
                       onSearch: () -> Unit, onDownloads: () -> Unit, onLibrary: () -> Unit, onSchedule: () -> Unit) {
    val color = MaterialTheme.colorScheme.onBackground
    Row(Modifier.fillMaxWidth().glass(dark, 30).padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        val items = listOf(Triple("Каталог", !searching, onCatalog),
            Triple("Поиск", searching, onSearch), Triple("Расписание", false, onSchedule), Triple("Мои аниме", false, onLibrary), Triple("Загрузки", false, onDownloads))
        for ((label, selected, action) in items) {
            Column(Modifier.weight(1f).clip(RoundedCornerShape(24.dp))
                .background(if (selected) Color.White.copy(alpha = if (dark) .15f else .70f) else Color.Transparent)
                .clickable(role = Role.Button, onClick = action).heightIn(min = 52.dp).padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                Text(when(label) { "Каталог" -> "▦"; "Поиск" -> "⌕"; "Загрузки" -> "↓"; "Расписание" -> "▤"; else -> "♡" },
                    fontSize = 21.sp, color = color, lineHeight = 24.sp)
                Text(label, fontSize = 10.sp, color = color, fontWeight = if(selected) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}
