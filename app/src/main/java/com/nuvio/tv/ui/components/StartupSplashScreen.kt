package com.nuvio.tv.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioPrimitives
import com.nuvio.tv.ui.theme.NuvioTheme

@Composable
fun StartupSplashScreen(
    profileColorHex: String?,
    profileBackgroundUrl: String?,
    backgroundCacheKey: String? = null,
    skipGradient: Boolean = false,
    brandWordmarkRes: Int? = null,
    modifier: Modifier = Modifier
) {
    val avatarColor = remember(profileColorHex) {
        profileColorHex?.let {
            runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull()
        } ?: NuvioPrimitives.blue500
    }

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        if (!profileBackgroundUrl.isNullOrBlank()) {
            val context = LocalContext.current
            val imageRequest = remember(context, profileBackgroundUrl, backgroundCacheKey) {
                val imageData: Any = if (profileBackgroundUrl.startsWith("file:")) {
                    java.io.File(java.net.URI(profileBackgroundUrl))
                } else {
                    profileBackgroundUrl
                }
                val request = ImageRequest.Builder(context)
                    .data(imageData)
                    .crossfade(false)
                if (backgroundCacheKey != null) {
                    request.memoryCacheKey(backgroundCacheKey)
                        .diskCacheKey(backgroundCacheKey)
                        .placeholderMemoryCacheKey(backgroundCacheKey)
                }
                request.build()
            }
            AsyncImage(
                model = imageRequest,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else if (!skipGradient) {
            val (verticalBrush, horizontalBrush) = remember(avatarColor) {
                val baseBg = Color(0xFF121212)
                val baseBgElevated = NuvioPrimitives.neutral875
                val gradientTop = lerp(baseBgElevated, avatarColor, 0.3f)
                val gradientMid = lerp(baseBg, avatarColor, 0.14f)
                val halfFadeStrong = avatarColor.copy(alpha = 0.26f)
                val halfFadeSoft = avatarColor.copy(alpha = 0.08f)
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0f to gradientTop,
                        0.42f to gradientMid,
                        1f to baseBg
                    )
                ) to Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0f to halfFadeStrong,
                        0.45f to halfFadeSoft,
                        0.72f to Color.Transparent,
                        1f to Color.Transparent
                    )
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .background(brush = verticalBrush)
                    .background(brush = horizontalBrush)
            )
        }

        val nefes = rememberInfiniteTransition(label = "nefes").animateFloat(
            initialValue = 0.97f,
            targetValue = 1.03f,
            animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Reverse),
            label = "nefesOlcek"
        )

        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            BrandWordmark(
                modifier = Modifier.height(110.dp).graphicsLayer {
                    scaleX = nefes.value
                    scaleY = nefes.value
                },
                contentDescription = stringResource(R.string.cd_nuvio_logo),
                drawableOverride = brandWordmarkRes
            )
            Spacer(modifier = Modifier.height(NuvioTheme.spacing.xxl))
            androidx.tv.material3.Text(
                text = "Uygulama sizin için eklentilerle hazırlanıyor. Lütfen bekleyiniz...",
                color = Color.White.copy(alpha = 0.7f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp)
            )
            Spacer(modifier = Modifier.height(NuvioTheme.spacing.xxl))
            DarkTvYukleme()
        }
    }
}

private val YUKLEME_YAZILARI = listOf(
    "Bağlantı kuruluyor",
    "Eklentiler hazırlanıyor",
    "Kategoriler diziliyor",
    "Posterler getiriliyor",
    "Top 10 listeleri güncelleniyor",
    "Son dokunuşlar yapılıyor"
)

/** Altın renkli, parıltılı yükleme çubuğu. Yüzde süreye göre ilerler, gerçek indirme oranı değildir. */
@Composable
private fun DarkTvYukleme() {
    val altin = Color(0xFFC9A052)
    val ilerleme = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        ilerleme.animateTo(0.7f, tween(1600, easing = LinearOutSlowInEasing))
        ilerleme.animateTo(0.97f, tween(20_000, easing = LinearOutSlowInEasing))
    }
    var sira by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_300L)
            sira = (sira + 1) % YUKLEME_YAZILARI.size
        }
    }
    val parilti by rememberInfiniteTransition(label = "parilti").animateFloat(
        initialValue = -0.3f,
        targetValue = 1.3f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing)),
        label = "pariltiKonumu"
    )
    Canvas(modifier = Modifier.width(320.dp).height(6.dp)) {
        val yuvarlak = CornerRadius(size.height / 2)
        drawRoundRect(color = Color.White.copy(alpha = 0.12f), cornerRadius = yuvarlak)
        val dolu = size.width * ilerleme.value
        val merkez = dolu * parilti
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(altin, Color(0xFFFFE7B0), altin),
                startX = merkez - 60.dp.toPx(),
                endX = merkez + 60.dp.toPx()
            ),
            size = Size(dolu, size.height),
            cornerRadius = yuvarlak
        )
    }
    Spacer(modifier = Modifier.height(12.dp))
    Crossfade(targetState = sira, animationSpec = tween(350), label = "yuklemeYazisi") { i ->
        androidx.tv.material3.Text(
            text = "${YUKLEME_YAZILARI[i]}…",
            color = altin,
            fontSize = 14.sp
        )
    }
    androidx.tv.material3.Text(
        text = "%${(ilerleme.value * 100).toInt()}",
        color = Color.White.copy(alpha = 0.45f),
        fontSize = 12.sp
    )
}
