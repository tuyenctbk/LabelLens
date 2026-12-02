package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun AnimatedSplashOverlay(
    onFinished: () -> Unit
) {
    val logoScale = remember { Animatable(0.68f) }
    val logoAlpha = remember { Animatable(0f) }
    val bracketProgress = remember { Animatable(0f) }
    val titleAlpha = remember { Animatable(0f) }
    val titleTranslationY = remember { Animatable(32f) }
    val badgeAlpha = remember { Animatable(0f) }
    val scanBeamProgress = remember { Animatable(0f) }

    val pulseTransition = rememberInfiniteTransition(label = "splashOptical")
    val ringScale by pulseTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.44f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ringScale"
    )
    val ringAlpha by pulseTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ringAlpha"
    )
    val orbitAngle by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbitAngle"
    )

    LaunchedEffect(Unit) {
        launch {
            logoAlpha.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
        }
        launch {
            logoScale.animateTo(
                1f,
                spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
        launch {
            delay(100)
            bracketProgress.animateTo(
                1f,
                spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
        launch {
            delay(180)
            scanBeamProgress.animateTo(1f, tween(680, easing = FastOutSlowInEasing))
        }
        launch {
            delay(220)
            titleAlpha.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
        }
        launch {
            delay(220)
            titleTranslationY.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
        }
        launch {
            delay(380)
            badgeAlpha.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
        }
        delay(1150)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF124B3A),
                        Color(0xFF063024),
                        Color(0xFF031A14)
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.size(188.dp),
                contentAlignment = Alignment.Center
            ) {
                // Expanding optical pulse ring + dual focus arcs + converging viewfinder brackets
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val baseRadius = size.minDimension * 0.34f
                    val mint = Color(0xFF5CE1A6)
                    val gold = Color(0xFFF3C97A)

                    // Expanding pulse wave
                    drawCircle(
                        color = mint.copy(alpha = ringAlpha),
                        radius = baseRadius * ringScale,
                        center = center,
                        style = Stroke(width = 2.dp.toPx())
                    )

                    // Counter-rotating precision lens arcs
                    val arcInset = size.minDimension * 0.14f
                    val arcSize = Size(size.width - arcInset * 2f, size.height - arcInset * 2f)
                    drawArc(
                        color = mint.copy(alpha = 0.42f * bracketProgress.value),
                        startAngle = orbitAngle,
                        sweepAngle = 72f,
                        useCenter = false,
                        topLeft = Offset(arcInset, arcInset),
                        size = arcSize,
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = gold.copy(alpha = 0.38f * bracketProgress.value),
                        startAngle = -orbitAngle + 140f,
                        sweepAngle = 54f,
                        useCenter = false,
                        topLeft = Offset(arcInset + 8.dp.toPx(), arcInset + 8.dp.toPx()),
                        size = Size(arcSize.width - 16.dp.toPx(), arcSize.height - 16.dp.toPx()),
                        style = Stroke(width = 1.75.dp.toPx(), cap = StrokeCap.Round)
                    )

                    // Converging viewfinder brackets
                    val spread = (1f - bracketProgress.value) * 18.dp.toPx()
                    val pad = 16.dp.toPx() - spread
                    val left = pad
                    val top = pad
                    val right = size.width - pad
                    val bottom = size.height - pad
                    val len = 18.dp.toPx()
                    val sw = 2.6.dp.toPx()
                    val bCol = mint.copy(alpha = 0.85f * bracketProgress.value)

                    drawLine(bCol, Offset(left, top + len), Offset(left, top), sw, StrokeCap.Round)
                    drawLine(bCol, Offset(left, top), Offset(left + len, top), sw, StrokeCap.Round)
                    drawLine(bCol, Offset(right - len, top), Offset(right, top), sw, StrokeCap.Round)
                    drawLine(bCol, Offset(right, top), Offset(right, top + len), sw, StrokeCap.Round)
                    drawLine(bCol, Offset(left, bottom - len), Offset(left, bottom), sw, StrokeCap.Round)
                    drawLine(bCol, Offset(left, bottom), Offset(left + len, bottom), sw, StrokeCap.Round)
                    drawLine(bCol, Offset(right - len, bottom), Offset(right, bottom), sw, StrokeCap.Round)
                    drawLine(bCol, Offset(right, bottom - len), Offset(right, bottom), sw, StrokeCap.Round)
                }

                // Emblem container with GPU-accelerated scale & specular scan sweep
                Box(
                    modifier = Modifier
                        .size(120.dp)
                        .graphicsLayer {
                            scaleX = logoScale.value
                            scaleY = logoScale.value
                            alpha = logoAlpha.value
                        }
                        .clip(CircleShape)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_labellens_v3_1796208292153),
                        contentDescription = stringResource(R.string.cd_app_emblem),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )

                    if (scanBeamProgress.value in 0.01f..0.99f) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val y = size.height * scanBeamProgress.value
                            drawLine(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color(0xFF5CE1A6).copy(alpha = 0.85f),
                                        Color.White.copy(alpha = 0.95f),
                                        Color(0xFF5CE1A6).copy(alpha = 0.85f),
                                        Color.Transparent
                                    )
                                ),
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = 3.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer {
                    alpha = titleAlpha.value
                    translationY = titleTranslationY.value
                }
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.displaySmall,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.tagline),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFB3F0D5)
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xFF5CE1A6).copy(alpha = 0.14f),
                modifier = Modifier.graphicsLayer { alpha = badgeAlpha.value }
            ) {
                Text(
                    text = stringResource(R.string.splash_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF8BEAC0),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }
    }
}
