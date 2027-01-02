package com.rachelsenglish.practice

import android.graphics.RenderEffect
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*

class BackdropSource(val layer: GraphicsLayer) {var origin by mutableStateOf(Offset.Zero)}
val LocalBackdropSource=staticCompositionLocalOf<BackdropSource?> {null}
val FrostedMaterialKey=SemanticsPropertyKey<Boolean>("FrostedMaterial")
@Composable fun rememberBackdropSource(): BackdropSource {
    val layer=rememberGraphicsLayer();return remember(layer){BackdropSource(layer)}
}
@Composable fun Modifier.captureBackdrop(source: BackdropSource,enabled: Boolean=true): Modifier {
    if(!enabled)return this
    val view=LocalView.current
    return onGloballyPositioned {val screen=IntArray(2);view.getLocationOnScreen(screen);source.origin=it.positionInWindow()+Offset(screen[0].toFloat(),screen[1].toFloat())}
        .drawWithContent {source.layer.record {this@drawWithContent.drawContent()};drawLayer(source.layer)}
}

/** Deterministic 64x64 monochrome grain tile cached once per process to prevent blur color banding. */
private val GlassNoisePaint: android.graphics.Paint by lazy {
    val size=64
    val pixels=IntArray(size*size)
    var seed=0x5DEECE66DL
    for(i in pixels.indices){
        seed=(seed*25214903917L+11L) and 0xFFFFFFFFFFFFL
        val v=((seed ushr 40) and 0xFFL).toInt()
        // Subtle light/dark speckle at ~2.2% alpha so etched glass stays tactile without muddying text
        val luma=if(v>=128)255 else 0
        val alpha=if(v>=128)6 else 4
        pixels[i]=(alpha shl 24) or (luma shl 16) or (luma shl 8) or luma
    }
    val bmp=android.graphics.Bitmap.createBitmap(pixels,size,size,android.graphics.Bitmap.Config.ARGB_8888)
    android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        shader=android.graphics.BitmapShader(bmp,android.graphics.Shader.TileMode.REPEAT,android.graphics.Shader.TileMode.REPEAT)
    }
}

enum class SurfaceWeight {Chip,Player,Panel}
@Composable fun FrostedSurface(modifier: Modifier=Modifier,radius: Dp=28.dp,weight: SurfaceWeight=SurfaceWeight.Player,content: @Composable BoxScope.()->Unit) {
    val palette=LocalPracticePalette.current;val dark=palette.dark
    val style=LocalMaterialStyle.current;val source=LocalBackdropSource.current
    val frosted=style.frosted&&source!=null
    val shape=RoundedCornerShape(radius)
    val tint=if(style.highContrast)palette.surface else if(dark)when(weight){
        SurfaceWeight.Chip->Color(0xff1e2734)
        SurfaceWeight.Player->Color(0xff1a2433)
        SurfaceWeight.Panel->Color(0xff1d2632)
    } else when(weight){
        SurfaceWeight.Chip->Color(0xfffbfdff)
        SurfaceWeight.Player->Color(0xfff8fafe)
        SurfaceWeight.Panel->Color(0xfff9fbff)
    }
    val opacity=if(frosted)when(weight){
        SurfaceWeight.Chip->if(dark).82f else .85f
        SurfaceWeight.Player->if(dark).70f else .76f
        SurfaceWeight.Panel->if(dark).86f else .90f
    } else 1f
    val blurRadius=when(weight){
        SurfaceWeight.Panel->28.dp
        SurfaceWeight.Player->24.dp
        SurfaceWeight.Chip->20.dp
    }
    // Only this small surface has a filtered buffer. Never blur the buttons or text.
    val material=if(frosted)Modifier.sampleBackdrop(source!!,blurRadius,dark) else Modifier
    val outerBorderColor=if(style.highContrast)palette.muted
        else if(dark)Color.White.copy(alpha=.16f)
        else Color(0xff1a2d45).copy(alpha=.09f)
    Box(
        modifier
            .shadow(
                elevation=if(weight==SurfaceWeight.Chip)8.dp else if(weight==SurfaceWeight.Panel)24.dp else 18.dp,
                shape=shape,
                ambientColor=if(dark)Color.Black.copy(alpha=.28f) else Color(0xff1a2d45).copy(alpha=.06f),
                spotColor=if(dark)Color.Black.copy(alpha=.38f) else Color(0xff1a2d45).copy(alpha=.14f)
            )
            .clip(shape)
            .then(material)
            .background(tint.copy(alpha=opacity))
            .drawWithCache {
                val topSheen=Brush.verticalGradient(
                    0f to Color.White.copy(alpha=if(dark).09f else .62f),
                    .42f to Color.Transparent,
                    1f to Color(0xff2c4d75).copy(alpha=if(dark).04f else .02f)
                )
                onDrawBehind {
                    if(!style.highContrast){
                        drawRect(topSheen)
                        if(frosted){
                            drawIntoCanvas {canvas->
                                canvas.nativeCanvas.drawRect(0f,0f,size.width,size.height,GlassNoisePaint)
                            }
                        }
                    }
                }
            }
            .border(if(style.highContrast)1.25.dp else .75.dp,outerBorderColor,shape)
            .semantics {this[FrostedMaterialKey]=frosted},
        content=content
    )
}
@Composable private fun Modifier.sampleBackdrop(source: BackdropSource,blur: Dp,dark: Boolean): Modifier {
    val view=LocalView.current
    var origin by remember {mutableStateOf(Offset.Zero)}
    var positioned by remember {mutableStateOf(false)}
    val filtered=rememberGraphicsLayer()
    val radius=with(androidx.compose.ui.platform.LocalDensity.current){blur.toPx()}
    val effect=remember(radius,dark){
        if(Build.VERSION.SDK_INT>=31){
            val blurEffect=RenderEffect.createBlurEffect(radius,radius,android.graphics.Shader.TileMode.CLAMP)
            val sat=android.graphics.ColorMatrix().apply {setSaturation(if(dark)1.38f else 1.45f)}
            if(!dark){
                // Subtle luminance lift turns blurred dark covers into luminous pastel glow instead of muddy gray.
                sat.postConcat(android.graphics.ColorMatrix(floatArrayOf(
                    1f,0f,0f,0f,8f,
                    0f,1f,0f,0f,8f,
                    0f,0f,1f,0f,8f,
                    0f,0f,0f,1f,0f
                )))
            }
            val vibrancy=RenderEffect.createColorFilterEffect(android.graphics.ColorMatrixColorFilter(sat))
            RenderEffect.createChainEffect(vibrancy,blurEffect).asComposeRenderEffect()
        } else null
    }
    return onGloballyPositioned {val screen=IntArray(2);view.getLocationOnScreen(screen);origin=it.positionInWindow()+Offset(screen[0].toFloat(),screen[1].toFloat());positioned=true}
        .drawWithContent {
            if(positioned&&source.layer.size.width>0&&source.layer.size.height>0){
                filtered.renderEffect=effect
                filtered.record {
                    val offset=source.origin-origin
                    translate(offset.x,offset.y){drawLayer(source.layer)}
                }
                drawLayer(filtered)
            }
            drawContent()
        }
}
