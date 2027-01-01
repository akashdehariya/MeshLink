package com.akashdehariya.meshlink.ui.components

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akashdehariya.meshlink.ui.theme.Amber
import com.akashdehariya.meshlink.ui.theme.Cyan
import com.akashdehariya.meshlink.ui.theme.Danger
import com.akashdehariya.meshlink.ui.theme.Emerald
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

@Composable
fun NodeAvatar(
    label: String,
    color: Color,
    size: Dp = 42.dp,
    isBroadcast: Boolean = false
) {
    val mod = if (isBroadcast) {
        Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.32f))
            .background(Brush.linearGradient(listOf(Emerald, Cyan)))
    } else {
        Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.32f))
            .background(color)
    }
    Box(modifier = mod, contentAlignment = Alignment.Center) {
        Text(
            text = if (isBroadcast) "#" else label.take(1).uppercase(),
            color = Color(0xFF061018),
            fontWeight = FontWeight.ExtraBold,
            fontSize = (size.value * 0.42f).sp
        )
    }
}

@Composable
fun StatusPill(text: String, tint: Color) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = tint.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.4f))
    ) {
        Text(
            text = text,
            color = tint,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun SignalBars(bars: Int, modifier: Modifier = Modifier) {
    val clamped = bars.coerceIn(0, 4)
    val activeColor = when (clamped) {
        4, 3 -> Emerald
        2 -> Amber
        1 -> Danger
        else -> Color(0xFF475569)
    }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        listOf(5.dp, 8.dp, 11.dp, 14.dp).forEachIndexed { idx, h ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(h)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(if (idx < clamped) activeColor else Color(0xFF283A3D))
            )
        }
    }
}

@Composable
fun HealthGradeBadge(grade: String) {
    val tint = when (grade.uppercase()) {
        "A" -> Emerald
        "B" -> Cyan
        "C" -> Amber
        else -> Danger
    }
    StatusPill("Grade ${grade.uppercase()}", tint)
}

@Composable
fun QrCodeImage(content: String, size: Dp = 180.dp) {
    val bitmap = remember(content) {
        try {
            val px = 420
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, px, px)
            val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.RGB_565)
            val fg = AndroidColor.parseColor("#0D1F21")
            val bg = AndroidColor.parseColor("#EEF7F5")
            for (x in 0 until px) {
                for (y in 0 until px) {
                    bmp.setPixel(x, y, if (matrix.get(x, y)) fg else bg)
                }
            }
            bmp.asImageBitmap()
        } catch (_: Exception) {
            null
        }
    }
    if (bitmap != null) {
        Surface(
            color = Color(0xFFEEF7F5),
            shape = RoundedCornerShape(14.dp)
        ) {
            Image(
                bitmap = bitmap,
                contentDescription = "QR Pairing Code",
                modifier = Modifier
                    .size(size)
                    .padding(10.dp)
            )
        }
    }
}
