package dev.yummyglass.app

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
        val shader: android.graphics.Shader? = if (Build.VERSION.SDK_INT >= 33) runCatching {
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
internal fun GlassNavigation(dark: Boolean, active: AppSection, sidebar: Boolean,
                             modifier: Modifier = Modifier, onNavigate: (AppSection) -> Unit) {
    val color = MaterialTheme.colorScheme.onBackground
    val entries = AppSection.entries
    if (sidebar) {
        Column(modifier.glass(dark, 26).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("YummyGlass", color = color, fontWeight = FontWeight.SemiBold,
                fontSize = 19.sp, modifier = Modifier.padding(12.dp))
            entries.forEach { section ->
                val selected = section == active
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
                    .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .16f) else Color.Transparent)
                    .selectable(selected, role = Role.Tab, onClick = { onNavigate(section) })
                    .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    NavGlyph(section, color)
                    Text(section.label, color = color, fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    } else {
        Row(modifier.glass(dark, 30).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            entries.forEach { section ->
                val selected = section == active
                Column(Modifier.weight(1f).clip(RoundedCornerShape(24.dp))
                    .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .15f) else Color.Transparent)
                    .selectable(selected, role = Role.Tab, onClick = { onNavigate(section) })
                    .heightIn(min = 56.dp).padding(vertical = 7.dp, horizontal = 1.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    NavGlyph(section, color)
                    Spacer(Modifier.height(3.dp))
                    Text(section.label, color = color, fontSize = 10.sp, maxLines = 2,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}

@Composable
private fun NavGlyph(section: AppSection, color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val u = size.width / 24f
        val stroke = 1.65f * u
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        fun line(x: Float, y: Float, x2: Float, y2: Float) =
            drawLine(color, p(x,y), p(x2,y2), stroke, cap = StrokeCap.Round)
        fun box(x: Float, y: Float, w: Float, h: Float, radius: Float = 2f) =
            drawRoundRect(color, p(x,y), Size(w*u,h*u), CornerRadius(radius*u), style = Stroke(stroke))
        when(section) {
            AppSection.CATALOG -> {
                box(3f,3f,7f,7f); box(14f,3f,7f,7f)
                box(3f,14f,7f,7f); box(14f,14f,7f,7f)
            }
            AppSection.SEARCH -> {
                drawCircle(color, 6.5f*u, p(10f,10f), style = Stroke(stroke))
                line(15f,15f,21f,21f)
            }
            AppSection.SCHEDULE -> {
                box(3f,5f,18f,16f,3f); line(3f,10f,21f,10f)
                line(8f,3f,8f,7f); line(16f,3f,16f,7f)
                line(8f,15f,10f,15f); line(14f,15f,16f,15f)
            }
            AppSection.LIBRARY -> {
                box(4f,3f,5f,18f,1f); box(12f,3f,5f,18f,1f)
                line(5.5f,7f,7.5f,7f); line(13.5f,7f,15.5f,7f)
                line(20f,5f,22f,20f)
            }
            AppSection.DOWNLOADS -> {
                line(12f,3f,12f,15f); line(7f,10f,12f,15f); line(17f,10f,12f,15f)
                line(4f,17f,4f,21f); line(4f,21f,20f,21f); line(20f,17f,20f,21f)
            }
        }
    }
}
