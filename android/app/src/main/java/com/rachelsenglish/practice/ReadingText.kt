package com.rachelsenglish.practice

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.floor

private data class ReadingStroke(val start: Int,val end: Int,val progress: State<Float>,val opacity: State<Float>)

internal fun findExpressionRanges(fullText: String, expressions: List<Expression>): List<IntRange> {
    if (fullText.isEmpty() || expressions.isEmpty()) return emptyList()
    val candidates = mutableListOf<IntRange>()
    for (expr in expressions) {
        val needle = expr.text.trim()
        if (needle.isEmpty()) continue
        val idx = fullText.indexOf(needle, ignoreCase = true)
        if (idx >= 0) {
            candidates.add(idx until (idx + needle.length).coerceAtMost(fullText.length))
        }
    }
    if (candidates.isEmpty()) return emptyList()
    candidates.sortWith(compareBy<IntRange> { it.first }.thenByDescending { it.last })
    val merged = mutableListOf<IntRange>()
    for (range in candidates) {
        val last = merged.lastOrNull()
        if (last == null || range.first > last.last) {
            merged.add(range)
        }
    }
    return merged
}

@Composable fun ReadingText(sentence: Sentence,active: Boolean,sourceProvider: ()->Double,reduced: Boolean,onFocusLine: ((Int,Int)->Unit)?=null) {
    val palette=LocalPracticePalette.current
    val contrast=LocalMaterialStyle.current.highContrast
    val source=if(active)sourceProvider() else -1.0
    var layout by remember(sentence.id) {mutableStateOf<TextLayoutResult?>(null)}
    val expressionRanges=remember(sentence.id,sentence.phrases,sentence.expressions) {
        if(sentence.expressions.isEmpty()) emptyList()
        else findExpressionRanges(sentence.phrases.joinToString(" ") {it.text},sentence.expressions)
    }
    val highlightColor=remember(palette.dark,contrast,active) {
        val base=if(palette.dark) Color(0xFFF5B942) else Color(0xFFE8A838)
        val alpha=when {
            !active -> 0f
            contrast -> if(palette.dark) .20f else .22f
            else -> if(palette.dark) .14f else .15f
        }
        base.copy(alpha=alpha)
    }
    val strokes=mutableListOf<ReadingStroke>()
    var spokenOffset=0
    val text=buildAnnotatedString {
        sentence.phrases.forEachIndexed {i,p ->
            if(i>0)append(" ")
            val start=length
            val speaking=active&&source>=p.start&&source<p.end
            if(active&&source>=p.start)spokenOffset=start+((p.text.length-1).coerceAtLeast(0)*phraseReadProgress(p.start,p.end,source)).toInt()
            val color=key(palette){animateColorAsState(if(speaking)palette.accent else if(contrast||active)palette.ink else palette.muted,if(reduced)snap() else tween(140),label="voice-color-$i").value}
            val retained=remember(sentence.id,i){floatArrayOf(0f)}
            if(active&&source>=0)retained[0]=phraseReadProgress(p.start,p.end,source)
            val progress=animateFloatAsState(retained[0],if(reduced)snap() else tween(45,easing=LinearEasing),label="voice-trace-$i")
            val opacity=animateFloatAsState(if(speaking)1f else 0f,if(reduced)snap() else tween(180),label="voice-release-$i")
            withStyle(SpanStyle(color=color)){append(p.text)}
            strokes.add(ReadingStroke(start,length,progress,opacity))
        }
        expressionRanges.forEach {range ->
            addStyle(SpanStyle(fontWeight=if(active) FontWeight.SemiBold else FontWeight.Medium),range.first,range.last+1)
        }
    }
    val measured=layout
    val focusLine=measured?.let {it.getLineForOffset(spokenOffset.coerceIn(0,(it.layoutInput.text.length-1).coerceAtLeast(0)))}
    val report by rememberUpdatedState(onFocusLine)
    val sourceReady=active&&source>=0
    LaunchedEffect(sourceReady,focusLine,measured?.getLineTop(focusLine?:0),measured?.getLineBottom(focusLine?:0)){if(sourceReady&&focusLine!=null&&measured!=null)report?.invoke(measured.getLineTop(focusLine).toInt(),measured.getLineBottom(focusLine).toInt())}
    Text(text,fontSize=21.sp,lineHeight=34.sp,onTextLayout={layout=it},modifier=Modifier.drawWithContent {
        val measured=layout
        if(measured!=null&&active&&expressionRanges.isNotEmpty()) {
            val hPad=2.5.dp.toPx()
            val vPad=5.dp.toPx()
            val radius=CornerRadius(5.dp.toPx(),5.dp.toPx())
            val maxIndex=(measured.layoutInput.text.length-1).coerceAtLeast(0)
            expressionRanges.forEach {range ->
                val start=range.first.coerceIn(0,maxIndex)
                val endExclusive=(range.last+1).coerceIn(start,measured.layoutInput.text.length)
                if(endExclusive<=start)return@forEach
                val firstLine=measured.getLineForOffset(start)
                val lastLine=measured.getLineForOffset((endExclusive-1).coerceIn(0,maxIndex))
                for(line in firstLine..lastLine) {
                    val from=maxOf(start,measured.getLineStart(line))
                    val to=minOf(endExclusive,measured.getLineEnd(line,visibleEnd=true))
                    if(to<=from)continue
                    val left=(measured.getBoundingBox(from).left-hPad).coerceAtLeast(0f)
                    val right=(measured.getBoundingBox(to-1).right+hPad).coerceAtMost(size.width)
                    val top=measured.getLineTop(line)+vPad
                    val bottom=measured.getLineBottom(line)-vPad
                    if(right>left&&bottom>top) {
                        drawRoundRect(
                            color=highlightColor,
                            topLeft=Offset(left,top),
                            size=Size(right-left,bottom-top),
                            cornerRadius=radius
                        )
                    }
                }
            }
        }
        drawContent()
        if(measured==null)return@drawWithContent
        strokes.forEach {trace ->
            if(trace.opacity.value<.01f||trace.progress.value<=0f||trace.end<=trace.start)return@forEach
            val read=trace.start+(trace.end-trace.start)*trace.progress.value
            val finalCharacter=floor(read).toInt().coerceIn(trace.start,trace.end-1)
            val firstLine=measured.getLineForOffset(trace.start)
            val lastLine=measured.getLineForOffset(finalCharacter)
            for(line in firstLine..lastLine){
                val from=maxOf(trace.start,measured.getLineStart(line))
                val to=minOf(trace.end,measured.getLineEnd(line,visibleEnd=true))
                if(to<=from)continue
                val left=measured.getBoundingBox(from).left
                val right=if(read>=to)measured.getBoundingBox(to-1).right else {
                    val box=measured.getBoundingBox(finalCharacter)
                    box.left+box.width*(read-finalCharacter).coerceIn(0f,1f)
                }
                val y=measured.getLineBaseline(line)+4.dp.toPx()
                if(right>left)drawLine(palette.accent.copy(alpha=(if(contrast)1f else .72f)*trace.opacity.value),Offset(left,y),Offset(right,y),(if(contrast)1.8.dp else 1.35.dp).toPx(),StrokeCap.Round)
            }
        }
    })
}
