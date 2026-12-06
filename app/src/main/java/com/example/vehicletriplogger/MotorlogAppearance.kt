package com.example.vehicletriplogger

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

private val MotorlogRed = Color(0xFFC0172D)
private val MotorlogAccent = Color(0xFFFF929E)
private val MotorlogSurface = Color(0xFF101010)
private val MotorlogRaisedSurface = Color(0xFF171717)

internal val MotorlogDarkColors = darkColorScheme(
    primary = MotorlogRed,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF330C13),
    onPrimaryContainer = MotorlogAccent,
    inversePrimary = Color(0xFFA91327),
    secondary = Color(0xFFDDDDDD),
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF330C13),
    onSecondaryContainer = Color.White,
    tertiary = Color(0xFFFFB0B8),
    onTertiary = Color.Black,
    tertiaryContainer = Color(0xFF300E14),
    onTertiaryContainer = Color.White,
    background = Color.Black,
    onBackground = Color.White,
    surface = MotorlogSurface,
    onSurface = Color.White,
    surfaceVariant = MotorlogRaisedSurface,
    onSurfaceVariant = Color(0xFFDDDDDD),
    inverseSurface = Color(0xFFDDDDDD),
    inverseOnSurface = Color.Black,
    surfaceTint = MotorlogRed,
    surfaceDim = Color.Black,
    surfaceBright = Color(0xFF252525),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = MotorlogSurface,
    surfaceContainer = MotorlogRaisedSurface,
    surfaceContainerHigh = Color(0xFF1D1D1D),
    surfaceContainerHighest = Color(0xFF252525),
    error = MotorlogAccent,
    onError = Color.Black,
    errorContainer = Color(0xFF360C14),
    onErrorContainer = Color.White,
    outline = Color(0xFF777777),
    outlineVariant = Color(0xFF4B4B4B),
)

@Composable
internal fun MotorlogSplash(onFinished: () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(progress) {
        progress.animateTo(1f, tween(850, easing = FastOutSlowInEasing))
        onFinished()
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(Modifier.size(152.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(144.dp)) {
                    val sweep = 290f * progress.value
                    drawArc(
                        color = MotorlogAccent.copy(alpha = 1f - progress.value * .35f),
                        startAngle = 135f,
                        sweepAngle = sweep,
                        useCenter = false,
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
                Image(
                    painter = painterResource(R.drawable.trip_logger_logo),
                    contentDescription = null,
                    modifier = Modifier.size(112.dp).graphicsLayer {
                        scaleX = .86f + progress.value * .14f
                        scaleY = scaleX
                    },
                )
            }
            Text(
                "Vehicle Trip Logger",
                modifier = Modifier.padding(top = 18.dp),
                style = MaterialTheme.typography.headlineSmall,
            )
        }
    }
}
