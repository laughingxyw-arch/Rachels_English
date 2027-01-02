@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.rachelsenglish.practice

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest

private val Ink: Color @Composable get()=LocalPracticePalette.current.ink
private val Muted: Color @Composable get()=LocalPracticePalette.current.muted
private val Accent: Color @Composable get()=LocalPracticePalette.current.accent
private val Backdrop: Color @Composable get()=LocalPracticePalette.current.background
private val Tint: Color @Composable get()=LocalPracticePalette.current.selected
private val Surface: Color @Composable get()=LocalPracticePalette.current.surface
val LibraryPullKey=SemanticsPropertyKey<Float>("LibraryPullFraction")
val RecordsProgressKey=SemanticsPropertyKey<Float>("RecordsProgress")
val DarkThemeKey=SemanticsPropertyKey<Boolean>("DarkTheme")
internal val LocalReduced=staticCompositionLocalOf {false}
private val LocalSeeking=staticCompositionLocalOf {false}
val CoverBadgeOpacityKey=SemanticsPropertyKey<Float>("CoverBadgeOpacity")
val ModeRollPositionKey=SemanticsPropertyKey<Float>("ModeRollPosition")
val ReadingFirstItemKey=SemanticsPropertyKey<Int>("ReadingFirstItem")
val ReadingFirstOffsetKey=SemanticsPropertyKey<Int>("ReadingFirstOffset")
val CourseTitleLineCountKey=SemanticsPropertyKey<Int>("CourseTitleLineCount")
val ReadingSceneActiveKey=SemanticsPropertyKey<Boolean>("ReadingSceneActive")
@Composable fun PracticeApp(model: PracticeModel) {
    val view=LocalView.current
    val homePlayback by remember(model){derivedStateOf {model.opened!=null&&model.hasPlaybackTask&&!model.quizAudioActive}}
    val environment=rememberVisualEnvironment()
    val style=materialStyle(environment,model.reduceTransparency,model.enhanceContrast)
    val dark=androidx.compose.foundation.isSystemInDarkTheme()
    val palette=remember(dark,style.highContrast){practicePalette(dark,style.highContrast)}
    val scheme=remember(palette){practiceColorScheme(palette)}
    val reduced=style.reducedMotion
    val backdrop=rememberBackdropSource()
    val recordsBackdrop=rememberBackdropSource()
    val detailBackdrop=rememberBackdropSource()
    val libraryState=rememberLazyGridState()
    val libraryTabHolder=rememberSaveable {intArrayOf(0)}
    var pendingSharedId by remember {mutableStateOf<String?>(null)}
    var quizOpen by rememberSaveable {mutableStateOf(false)}
    var quizJumpSeq by remember {mutableIntStateOf(0)}
    var quizJumpTarget by remember {mutableStateOf(false)}
    var expandedSeries by rememberSaveable {mutableStateOf(emptyList<String>())}
    var utilityPage by rememberSaveable {mutableStateOf<String?>(null)}
    val recordsProgress=remember {Animatable(if(utilityPage!=null)1f else 0f)}
    var recordsSeeking by remember {mutableStateOf(false)}
    var recordsToken by remember {mutableIntStateOf(0)}
    var recordsJob by remember {mutableStateOf<kotlinx.coroutines.Job?>(null)}
    var settings by rememberSaveable {mutableStateOf(false)}
    val settingsSheet=rememberModalBottomSheetState(skipPartiallyExpanded=true)
    var sceneSize by remember {mutableStateOf(IntSize.Zero)}
    var sheetHeight by remember {mutableFloatStateOf(0f)}
    var tabletSplitActive by remember {mutableStateOf(false)}
    val readingAwake=(model.readingLesson!=null||(tabletSplitActive&&model.opened!=null))&&utilityPage==null
    DisposableEffect(view,readingAwake){
        val previous=view.keepScreenOn
        view.keepScreenOn=readingAwake
        onDispose {view.keepScreenOn=previous}
    }
    val progressSpring=remember(sceneSize){courseProgressSpring(maxOf(sceneSize.width,sceneSize.height).toFloat())}
    val gestureScope=rememberCoroutineScope()
    val navigation=remember {SeekableTransitionState<OpenLesson?>(model.readingLesson)}
    val transition=rememberTransition(navigation,label="course-space")
    // Retained exit content must never sit above the destination's touch targets.
    // Keep separate transforms: AnimatedContent remembers each scene's enter spec.
    val homeTransform=remember(reduced){if(reduced)EnterTransition.None togetherWith ExitTransition.None else fadeIn(tween(120,delayMillis=80)) togetherWith fadeOut(tween(80))}
    val lessonTransform=remember(reduced){if(reduced)EnterTransition.None togetherWith ExitTransition.None else fadeIn(tween(120,delayMillis=80)) togetherWith fadeOut(tween(80))}
    homeTransform.targetContentZIndex=if(transition.targetState==null)1f else 0f
    lessonTransform.targetContentZIndex=if(transition.targetState!=null)1f else 0f
    val gesture=remember {Animatable(0f)}
    var seeking by remember {mutableStateOf(false)}
    var gestureToken by remember {mutableIntStateOf(0)}
    // Keep all shared geometry on one linear timeline. Apply physics to its progress,
    // rather than mixing bounds springs of different durations with a seekable gesture.
    LaunchedEffect(model.readingLesson,reduced,seeking,tabletSplitActive){if(!seeking){
        val next=model.readingLesson
        if(next!=null)gesture.snapTo(0f)
        // Course-to-course handoff stays inside the full-size reading surface.
        if(reduced||tabletSplitActive||navigation.currentState!=null&&next!=null&&model.inlineCourseId==next.course.id)navigation.snapTo(next)
        else navigation.animateTo(next,animationSpec=progressSpring)
    }}
    LaunchedEffect(utilityPage,reduced,recordsSeeking,tabletSplitActive) {
        if(utilityPage!=null&&!recordsSeeking){if(reduced||tabletSplitActive)recordsProgress.snapTo(1f) else recordsProgress.animateTo(1f,progressSpring)}
    }
    val closeRecords: ()->Unit={
        val token=++recordsToken;recordsJob?.cancel();recordsSeeking=true
        recordsJob=gestureScope.launch {
            if(reduced||tabletSplitActive)recordsProgress.snapTo(0f) else recordsProgress.animateTo(0f,progressSpring)
            if(token==recordsToken){utilityPage=null;recordsSeeking=false}
        }
    }
    PredictiveBackHandler(enabled=utilityPage!=null&&!settings&&!tabletSplitActive) {events->
        val token=++recordsToken;recordsJob?.cancel();recordsSeeking=true
        val initial=recordsProgress.value;val velocity=GestureVelocity()
        try {
            events.collect {velocity.add(it.progress,android.os.SystemClock.uptimeMillis());if(!reduced)recordsProgress.snapTo(initial*(1f-it.progress))}
            if(reduced)recordsProgress.snapTo(0f) else recordsProgress.animateTo(0f,progressSpring,initialVelocity=-initial*velocity.velocity)
            if(token==recordsToken)utilityPage=null
        } catch(_: CancellationException){withContext(NonCancellable){if(token==recordsToken){if(reduced)recordsProgress.snapTo(1f) else recordsProgress.animateTo(1f,progressSpring,initialVelocity=-initial*velocity.velocity)}}}
        finally {if(token==recordsToken)recordsSeeking=false}
    }
    androidx.activity.compose.BackHandler(enabled=tabletSplitActive&&utilityPage!=null&&!settings){utilityPage=null}
    androidx.activity.compose.BackHandler(enabled=!tabletSplitActive&&model.readingLesson==null&&utilityPage==null&&!settings&&quizOpen){
        quizOpen=false
        quizJumpTarget=false
        quizJumpSeq++
        model.stopQuizAudio()
    }
    PredictiveBackHandler(enabled=!tabletSplitActive&&model.readingLesson!=null&&!settings&&utilityPage==null) {events ->
        val origin=model.readingLesson
        val readingTicket=model.readingSessionId
        val token=++gestureToken
        val initial=if(seeking)gesture.value.coerceIn(0f,1f) else 0f
        val velocity=GestureVelocity()
        gesture.snapTo(initial);seeking=true
        val tracking=if(!reduced)gestureScope.launch {
            snapshotFlow {gesture.value to transition.totalDurationNanos}.collect {(progress,duration)->
                val geometryShare=if(duration>0L)(360_000_000f/duration).coerceAtMost(1f) else 1f
                navigation.seekTo((progress*geometryShare).coerceIn(0f,1f),null)
            }
        } else null
        try {
            events.collect {val progress=initial+(1f-initial)*it.progress;velocity.add(progress,android.os.SystemClock.uptimeMillis());if(!reduced)gesture.snapTo(progress)}
            // Stop the asynchronous finger follower before settling. The transition itself
            // owns the remaining geometry and must finish before the static card takes over.
            tracking?.cancelAndJoin()
            if(!reduced)coroutineScope {
                val fading=launch {gesture.animateTo(1f,progressSpring,initialVelocity=velocity.velocity)}
                navigation.animateTo(null,animationSpec=progressSpring)
                fading.cancelAndJoin();gesture.snapTo(1f)
            }
            if(token==gestureToken&&model.readingSessionId==readingTicket){if(reduced)navigation.snapTo(null);model.finishReadingBack(readingTicket)}
        } catch(_: CancellationException){withContext(NonCancellable){
            tracking?.cancelAndJoin()
            if(token==gestureToken&&model.readingSessionId==readingTicket){
                if(!reduced)coroutineScope {
                    val fading=launch {gesture.animateTo(0f,progressSpring,initialVelocity=velocity.velocity)}
                    navigation.animateTo(origin,animationSpec=progressSpring)
                    fading.cancelAndJoin();gesture.snapTo(0f)
                }
                if(reduced&&token==gestureToken&&model.readingSessionId==readingTicket)navigation.snapTo(origin)
            }
        }} finally {tracking?.cancel();if(token==gestureToken)seeking=false}
    }
    CompositionLocalProvider(LocalContentColor provides palette.ink,LocalPracticePalette provides palette,LocalReduced provides reduced,LocalSeeking provides seeking,LocalMaterialStyle provides style,LocalBackdropSource provides (if(tabletSplitActive)detailBackdrop else if(utilityPage!=null)recordsBackdrop else backdrop)) {
        MaterialTheme(colorScheme=scheme) {
            BoxWithConstraints(Modifier.fillMaxSize().testTag("app-root").semantics {this[DarkThemeKey]=dark}.onSizeChanged {sceneSize=it}.background(Backdrop).safeDrawingPadding()) {
                val split=useTabletSplitLayout(maxWidth.value.toInt(),maxHeight.value.toInt())
                SideEffect {if(tabletSplitActive!=split)tabletSplitActive=split}
                if(split) {
                    TabletSplitWorkspace(
                        model=model,
                        totalWidth=maxWidth,
                        detailBackdrop=detailBackdrop,
                        utilityPage=utilityPage,
                        onToggleRecords={model.stopQuizAudio();utilityPage=if(utilityPage=="records")null else "records"},
                        onToggleExpressions={model.stopQuizAudio();utilityPage=if(utilityPage=="expressions")null else "expressions"},
                        onToggleQuiz={
                            if(utilityPage=="quiz"){model.stopQuizAudio();utilityPage=null}
                            else {if(model.playback.running&&!model.playback.paused)model.pause();utilityPage="quiz"}
                        },
                        onCloseUtility={model.stopQuizAudio();utilityPage=null},
                        onOpenSettings={settings=true},
                        sheetScale={
                            val offset=if(settings&&sheetHeight>0f&&settingsSheet.hasExpandedState)settingsSheet.requireOffset() else Float.NaN
                            sheetBackgroundScale(offset,sceneSize.height.toFloat(),sheetHeight,reduced)
                        }
                    )
                } else {
                    val activeSharedId=model.readingLesson?.course?.id?:model.loadingId?:pendingSharedId?:model.opened?.course?.id
                    val needsMainBackdrop=style.frosted&&(model.readingLesson!=null||(homePlayback&&!quizOpen)||model.noticeBanner!=null||settings)
                    SharedTransitionLayout(Modifier.fillMaxSize().graphicsLayer {
                        // Read the sheet's live offset in the layer phase, not in composition.
                        // This also follows drag reversal and restores the background while hiding.
                        val offset=if(settings&&sheetHeight>0f&&settingsSheet.hasExpandedState)settingsSheet.requireOffset() else Float.NaN
                        val scale=sheetBackgroundScale(offset,sceneSize.height.toFloat(),sheetHeight,reduced)
                        scaleX=scale;scaleY=scale
                        translationX=-size.width*.22f*recordsProgress.value
                        alpha=(1f-recordsProgress.value).coerceIn(0f,1f)
                    }.testTag("reading-space").semantics {this[ReadingSceneActiveKey]=transition.currentState!=null||transition.targetState!=null}.then(if(utilityPage!=null)Modifier.clearAndSetSemantics {} else Modifier).captureBackdrop(backdrop,enabled=needsMainBackdrop)) {
                        val shared=this
                        transition.AnimatedContent(contentKey={it?.course?.id?:"home"},
                            transitionSpec={(if(targetState==null)homeTransform else lessonTransform).using(null)}) {open ->
                            if(open==null)Library(
                                model=model,
                                shared=shared,
                                visibility=this,
                                list=libraryState,
                                initialTab=libraryTabHolder[0],
                                onTabChange={libraryTabHolder[0]=it},
                                activeSharedCourseId=activeSharedId,
                                onOpenCourse={course->pendingSharedId=course.id;model.open(course)},
                                onOpenPhrasebook={pendingSharedId=PHRASEBOOK_COURSE_ID;model.openPhrasebook()},
                                quizOpen=quizOpen,
                                quizJumpSeq=quizJumpSeq,
                                quizJumpTarget=quizJumpTarget,
                                onQuizOpenChange={openQuiz->
                                    if(openQuiz!=quizOpen){
                                        if(openQuiz){
                                            if(model.playback.running&&!model.playback.paused)model.pause()
                                            model.trackFeature("quiz_open_swipe")
                                        }else model.stopQuizAudio()
                                    }
                                    quizOpen=openQuiz
                                },
                                expandedSeries=expandedSeries,
                                onToggleSeries={sid->expandedSeries=if(sid in expandedSeries)expandedSeries-sid else expandedSeries+sid},
                                records={model.trackFeature("study_records_open");utilityPage="records"},
                                expressions={model.trackFeature("expr_book_open");utilityPage="expressions"}
                            )
                            else LessonScreen(model,open,shared,this)
                        }
                    }
                    AnimatedVisibility(model.readingLesson!=null||(homePlayback&&!quizOpen),modifier=Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(if(utilityPage!=null)Modifier.clearAndSetSemantics {} else Modifier).graphicsLayer {alpha=if((seeking||model.opened==null)&&!homePlayback)(1f-gesture.value).coerceIn(0f,1f) else 1f},
                        enter=if(reduced)EnterTransition.None else fadeIn(tween(140))+slideInVertically(spring(1f,600f)){it/3},
                        exit=if(reduced)ExitTransition.None else fadeOut(tween(100))) {
                        CompositionLocalProvider(LocalBackdropSource provides backdrop){Transport(model,{settings=true},Modifier.fillMaxWidth(),interactive=(transition.targetState!=null||(homePlayback&&!quizOpen))&&utilityPage==null,home=transition.targetState==null&&homePlayback&&!quizOpen)}
                    }
                    if(utilityPage!=null) {
                        val isExpressions=utilityPage=="expressions"
                        Box(Modifier.fillMaxSize().graphicsLayer {
                            translationX=size.width*(1f-recordsProgress.value)
                            val offset=if(settings&&sheetHeight>0f&&settingsSheet.hasExpandedState)settingsSheet.requireOffset() else Float.NaN
                            val scale=sheetBackgroundScale(offset,sceneSize.height.toFloat(),sheetHeight,reduced)
                            scaleX=scale;scaleY=scale
                        }.testTag(if(isExpressions)"expressions-space" else "records-space").semantics {this[RecordsProgressKey]=recordsProgress.value}) {
                            val needsRecordsBackdrop=style.frosted&&((isExpressions&&homePlayback)||settings)
                            Box(Modifier.fillMaxSize().captureBackdrop(recordsBackdrop,enabled=needsRecordsBackdrop)) {
                                if(isExpressions) {
                                    ExpressionBookScreen(model,closeRecords,{course->closeRecords();model.open(course)},onStartQuiz={model.trackFeature("quiz_open_button");quizOpen=true;quizJumpTarget=true;quizJumpSeq++;closeRecords()})
                                } else {
                                    UtilityPage(model,closeRecords,{settings=true},{course->closeRecords();model.open(course)})
                                }
                            }
                            if(isExpressions) {
                                AnimatedVisibility(homePlayback,modifier=Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                                    enter=if(reduced)EnterTransition.None else fadeIn(tween(140))+slideInVertically(spring(1f,600f)){it/3},
                                    exit=if(reduced)ExitTransition.None else fadeOut(tween(100))) {
                                    CompositionLocalProvider(LocalBackdropSource provides recordsBackdrop){Transport(model,{settings=true},Modifier.fillMaxWidth(),interactive=true,home=true)}
                                }
                            }
                        }
                    }
                    NoticePill(model,Modifier.align(Alignment.TopCenter).padding(horizontal=20.dp).padding(top=8.dp))
                }
                PerfDiagnosticsOverlay(
                    enabled=model.perfOverlay,
                    modifier=Modifier.align(Alignment.TopCenter).padding(top=2.dp)
                )
            }
            if(settings&&(model.opened!=null||utilityPage!=null))SettingsSheet(model,environment.highContrast,settingsSheet,{sheetHeight=it},{settings=false},generalOnly=utilityPage=="records"||(utilityPage=="expressions"&&model.opened==null))
        }
    }
}
@Composable private fun SharedTransitionScope.containerModifier(c: Course,visibility: AnimatedVisibilityScope): Modifier {
    val reduced=LocalReduced.current;val seeking=LocalSeeking.current
    return Modifier.sharedBounds(rememberSharedContentState("container-${c.id}"),visibility,
        boundsTransform={_,_->if(reduced)snap() else tween(360,easing=LinearEasing)},
        enter=if(reduced)EnterTransition.None else if(seeking)fadeIn(tween(72,delayMillis=288)) else fadeIn(tween(180,delayMillis=80)),
        exit=if(reduced)ExitTransition.None else if(seeking)fadeOut(tween(72,delayMillis=288)) else fadeOut(tween(100)),
        resizeMode=SharedTransitionScope.ResizeMode.RemeasureToBounds,placeHolderSize=SharedTransitionScope.PlaceHolderSize.animatedSize)
}
@Composable private fun SharedTransitionScope.coverModifier(c: Course,visibility: AnimatedVisibilityScope): Modifier {
    val reduced=LocalReduced.current;val seeking=LocalSeeking.current
    return Modifier.sharedElement(rememberSharedContentState("cover-${c.id}"),visibility,
        boundsTransform={_,_->if(reduced)snap() else tween(360,easing=LinearEasing)})
}
@Composable private fun SharedTransitionScope.titleModifier(c: Course,visibility: AnimatedVisibilityScope): Modifier {
    val reduced=LocalReduced.current
    return Modifier.sharedElement(rememberSharedContentState("title-${c.id}"),visibility,
        boundsTransform={_,_->if(reduced)snap() else tween(360,easing=LinearEasing)}).skipToLookaheadSize()
}
@Composable internal fun CourseTitle(c: Course,modifier: Modifier,tagged: Boolean=true,unseen: Boolean=false) {
    var lines by remember(c.id){mutableIntStateOf(0)}
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(c.title,fontSize=17.sp,lineHeight=23.sp,fontWeight=FontWeight.Medium,
            modifier=modifier.weight(1f,fill=false).then(if(tagged)Modifier.testTag("course-title-${c.id}").semantics {this[CourseTitleLineCountKey]=lines} else Modifier),
            onTextLayout={if(lines!=it.lineCount)lines=it.lineCount})
        if(unseen)UnseenDot()
    }
}
@Composable private fun coverBadge(visibility: AnimatedVisibilityScope,library: Boolean): State<Float> {
    val reduced=LocalReduced.current
    return visibility.transition.animateFloat(transitionSpec={if(reduced)snap() else tween(360,easing=LinearEasing)},label="cover-duration") {
        if((it==EnterExitState.Visible)==library)1f else 0f
    }
}
@Composable internal fun Cover(c: Course,repo: CourseRepository,modifier: Modifier,badge: State<Float>,tagged: Boolean=true) {
    val bitmap by produceState<android.graphics.Bitmap?>(repo.cachedCover(c),c.id,c.version){
        // Decoding remains on IO; snapshot notifications return through the UI dispatcher.
        value=withContext(Dispatchers.Main.immediate){repo.cover(c)}
    }
    val imageBitmap=remember(bitmap){bitmap?.asImageBitmap()}
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(Tint)) {
        imageBitmap?.let {Image(it,null,Modifier.fillMaxSize().then(if(tagged)Modifier.testTag("cover-ready-${c.id}") else Modifier),contentScale=ContentScale.Crop)}
        Text("${c.seconds}s",fontSize=10.sp,color=Color.White,
            modifier=Modifier.align(Alignment.BottomEnd).padding(5.dp).graphicsLayer {alpha=badge.value}
                .then(if(tagged)Modifier.testTag("cover-duration-${c.id}").clearAndSetSemantics {this[CoverBadgeOpacityKey]=badge.value} else Modifier)
                .clip(RoundedCornerShape(5.dp)).background(Color.Black.copy(alpha=.55f)).padding(5.dp,2.dp))
    }
}
@Composable private fun Library(
    model: PracticeModel,
    shared: SharedTransitionScope,
    visibility: AnimatedVisibilityScope,
    list: LazyGridState,
    initialTab: Int,
    onTabChange: (Int)->Unit,
    activeSharedCourseId: String?,
    onOpenCourse: (Course)->Unit,
    onOpenPhrasebook: ()->Unit,
    quizOpen: Boolean,
    quizJumpSeq: Int,
    quizJumpTarget: Boolean,
    onQuizOpenChange: (Boolean)->Unit,
    expandedSeries: List<String>,
    onToggleSeries: (String)->Unit,
    records: ()->Unit,
    expressions: ()->Unit
) {
    val activeCourse by remember(model){derivedStateOf {model.opened?.course?.id.takeIf {model.hasPlaybackTask&&!model.quizAudioActive}}}
    val courses=model.courses
    val expressionCount=remember(courses){totalExpressionCount(courses)}
    val today=model.currentDay
    val overview=remember(model,model.studyRevision,today){studyOverview(model.studySnapshot(),today)}
    val wideLibrary=LocalConfiguration.current.screenWidthDp>=720
    val sidePad=if(wideLibrary)28.dp else 16.dp
    val todayMs=overview.byDay[today]?.effectiveMs?:0L
    val reduced=LocalReduced.current
    // Single hoisted transition animation shared across all library covers (instead of 26+ per-card TransitionAnimationState objects).
    val sharedCoverBadge=coverBadge(visibility,true)
    // Single flat 5-page HorizontalPager: Page 0 = standalone full-screen Quiz (negative screen),
    // Pages 1..4 = pure 4-tab Home Library (全部 · 街采 · 访谈 · 影视).
    // Eliminates nested same-axis pager fling conflicts so swiping never stutters or stalls mid-way.
    val totalPages=1+LibraryCategory.entries.size
    val pagerState=rememberPagerState(initialPage=if(quizOpen)0 else (1+initialTab.coerceIn(0,LibraryCategory.entries.lastIndex))){totalPages}
    val flingBehavior=PagerDefaults.flingBehavior(
        state=pagerState,
        snapPositionalThreshold=0.25f,
        snapAnimationSpec=spring(dampingRatio=0.92f,stiffness=460f)
    )
    val gridStates=remember(list){List(LibraryCategory.entries.size){idx->if(idx==0)list else LazyGridState()}}
    LaunchedEffect(pagerState){
        snapshotFlow {pagerState.settledPage}.collect {page->
            if(page==0)onQuizOpenChange(true)
            else {
                onQuizOpenChange(false)
                onTabChange(page-1)
            }
        }
    }
    LaunchedEffect(quizJumpSeq){
        if(quizJumpSeq>0){
            val target=if(quizJumpTarget)0 else 1
            if(pagerState.currentPage!=target){
                if(reduced)pagerState.scrollToPage(target)
                else pagerState.animateScrollToPage(target,animationSpec=spring(dampingRatio=0.90f,stiffness=440f))
            }
        }
    }
    val refreshState=remember {RefreshMotion()}
    val scope=rememberCoroutineScope()
    val density=LocalDensity.current
    val threshold=with(density){72.dp.toPx()}
    var refreshRequested by remember {mutableStateOf(false)}
    var refreshComplete by remember {mutableStateOf(false)}
    var refreshRequestId by remember {mutableIntStateOf(0)}
    val refreshing=refreshRequested&&model.syncing
    val haptic=LocalHapticFeedback.current
    val requestRefresh: ()->Unit={if(!model.syncing&&!refreshRequested){refreshRequested=true;refreshComplete=false;refreshRequestId++;refreshState.settle(scope,1f,reduced);model.sync()}}
    val latestRequest by rememberUpdatedState(requestRefresh)
    LaunchedEffect(refreshRequestId){
        if(refreshRequestId>0){
            snapshotFlow {model.syncing}.first {!it}
            refreshComplete=!model.messageIsError
            refreshRequested=false
            val gesture=refreshState.gestureVersion
            delay(if(reduced)0 else 280)
            if(gesture==refreshState.gestureVersion&&!model.syncing)refreshState.settle(scope,0f,reduced)
        }
    }
    LaunchedEffect(refreshState){snapshotFlow {refreshState.distanceFraction>=1f}.collect {crossed->if(crossed&&!model.syncing&&!refreshRequested)haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)}}
    val connection=remember(refreshState,threshold,reduced,pagerState) {object: NestedScrollConnection {
        override fun onPreScroll(available: Offset,source: NestedScrollSource): Offset {
            if(pagerState.currentPage==0||source!=NestedScrollSource.UserInput||model.syncing||refreshRequested||available.y>=0||refreshState.distanceFraction<=0)return Offset.Zero
            refreshComplete=false
            return Offset(0f,refreshState.drag(available.y,threshold))
        }
        override fun onPostScroll(consumed: Offset,available: Offset,source: NestedScrollSource): Offset {
            if(pagerState.currentPage==0||source!=NestedScrollSource.UserInput||model.syncing||refreshRequested||available.y<=0)return Offset.Zero
            refreshComplete=false
            return Offset(0f,refreshState.drag(available.y,threshold))
        }
        override suspend fun onPreFling(available: Velocity): Velocity {
            if(refreshState.distanceFraction<=0||model.syncing||refreshRequested)return Velocity.Zero
            if(refreshState.distanceFraction>=1f){latestRequest();refreshState.settle(scope,1f,reduced,available.y/threshold/2f)}
            else refreshState.settle(scope,0f,reduced,available.y/threshold/2f)
            return Velocity(0f,available.y)
        }
    }}
    var headerHeightPx by remember {mutableIntStateOf(0)}
    val headerHeightDp=with(density){headerHeightPx.toDp()}.coerceAtLeast(88.dp)
    val expandedSet=remember(expandedSeries){expandedSeries.toSet()}
    val accentRail=Accent.copy(alpha=.30f)
    val phrasebookSharedCourse=remember {Course(PHRASEBOOK_COURSE_ID,"直觉句库","收藏句子","","","", "",0,0)}

    Box(Modifier.fillMaxSize().nestedScroll(connection)
        .testTag("library-refresh").semantics {this[LibraryPullKey]=refreshState.distanceFraction;customActions=listOf(CustomAccessibilityAction("更新课程"){latestRequest();true})}) {
        HorizontalPager(
            state=pagerState,
            beyondViewportPageCount=4,
            flingBehavior=flingBehavior,
            verticalAlignment=Alignment.Top,
            modifier=Modifier.fillMaxSize().testTag("library-pager")
        ) {pageIndex->
            if(pageIndex==0) {
                ExpressionQuizPane(
                    model=model,
                    isActivePage=pagerState.settledPage==0,
                    sidePad=sidePad,
                    bottomPad=28.dp,
                    onClose={
                        model.stopQuizAudio()
                        scope.launch {
                            if(reduced)pagerState.scrollToPage(1)
                            else pagerState.animateScrollToPage(1,animationSpec=spring(dampingRatio=0.90f,stiffness=440f))
                        }
                    },
                    onOpenCourseSentence={course,sentenceId->
                        onQuizOpenChange(false)
                        model.openAtSentence(course,sentenceId,autoPlay=true)
                    },
                    modifier=Modifier.fillMaxSize()
                )
            } else {
                val catIdx=pageIndex-1
                val cat=LibraryCategory.entries[catIdx]
                // Bind shared elements and test tags strictly to settledPage so crossing 50% mid-swipe
                // never recomposes 12+ cards or triggers SharedTransitionLayout lookahead re-layout.
                val isCurrentPage=pagerState.settledPage==pageIndex
                val entries=remember(courses,cat,expandedSet,model.lastCourseId,model.seenCourseIds,overview){
                    buildLibraryEntries(courses,cat,expandedSet,model.lastCourseId){c->model.isCourseUnseen(c.id,overview.byCourse[c.id]?:0L)}
                }
                LazyVerticalGrid(
                    GridCells.Adaptive(360.dp),
                    state=gridStates[catIdx],
                    contentPadding=PaddingValues(sidePad,headerHeightDp+10.dp,sidePad,if(activeCourse!=null)192.dp else 24.dp),
                    horizontalArrangement=Arrangement.spacedBy(20.dp),
                    verticalArrangement=Arrangement.spacedBy(8.dp),
                    modifier=Modifier.fillMaxSize().graphicsLayer {translationY=72.dp.toPx()*refreshState.distanceFraction}
                        .then(if(isCurrentPage)Modifier.testTag("library") else Modifier.testTag("library-page-${cat.id}"))
                ) {
                    if(cat==LibraryCategory.ALL) {
                        val hasSaved=model.savedChunks.isNotEmpty()
                        val hasExpressions=expressionCount>0
                        // Always anchor key "home-practice-hub" at index 0 so async catalog sync
                        // never prepends a new item above the visible viewport and scrolls it out of view.
                        item(key="home-practice-hub",span={GridItemSpan(maxLineSpan)}) {
                            if(hasSaved||hasExpressions) {
                                Row(
                                    Modifier.widthIn(max=560.dp).fillMaxWidth().padding(bottom=4.dp),
                                    horizontalArrangement=Arrangement.spacedBy(8.dp),
                                    verticalAlignment=Alignment.CenterVertically
                                ) {
                                    if(hasSaved) {
                                        val attachPbShared=isCurrentPage&&activeSharedCourseId==PHRASEBOOK_COURSE_ID
                                        val pbShared=if(attachPbShared)with(shared){containerModifier(phrasebookSharedCourse,visibility)} else Modifier
                                        Row(Modifier.weight(1f).height(46.dp).then(pbShared)
                                            .clip(RoundedCornerShape(14.dp)).background(Surface)
                                            .then(if(attachPbShared)with(shared){Modifier.skipToLookaheadSize()} else Modifier)
                                            .clickable(interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.Button,onClick=onOpenPhrasebook)
                                            .then(if(isCurrentPage)Modifier.testTag("quick-phrasebook") else Modifier)
                                            .padding(horizontal=12.dp),
                                            verticalAlignment=Alignment.CenterVertically,
                                            horizontalArrangement=Arrangement.spacedBy(4.dp,Alignment.CenterHorizontally)) {
                                            Text("收藏",fontSize=12.sp,color=Muted,maxLines=1)
                                            Text("${model.savedChunks.size} 句",fontSize=13.sp,fontWeight=FontWeight.Medium,color=Ink,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                        }
                                    }
                                    if(hasExpressions) {
                                        Row(Modifier.weight(1f).height(46.dp)
                                            .clip(RoundedCornerShape(14.dp)).background(Surface)
                                            .clickable(interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.Button,onClick=expressions)
                                            .then(if(isCurrentPage)Modifier.testTag("quick-expressions") else Modifier)
                                            .padding(horizontal=12.dp),
                                            verticalAlignment=Alignment.CenterVertically,
                                            horizontalArrangement=Arrangement.spacedBy(4.dp,Alignment.CenterHorizontally)) {
                                            Text("表达本",fontSize=12.sp,color=Muted,maxLines=1)
                                            Text("$expressionCount",fontSize=13.sp,fontWeight=FontWeight.Medium,color=Ink,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                        }
                                        Row(Modifier.weight(0.82f).height(46.dp)
                                            .clip(RoundedCornerShape(14.dp)).background(Surface)
                                            .clickable(interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.Button,onClick={
                                                model.trackFeature("quiz_open_button")
                                                scope.launch {
                                                    if(reduced)pagerState.scrollToPage(0)
                                                    else pagerState.animateScrollToPage(0,animationSpec=spring(dampingRatio=0.90f,stiffness=440f))
                                                }
                                            })
                                            .then(if(isCurrentPage)Modifier.testTag("quick-quiz") else Modifier)
                                            .padding(horizontal=10.dp),
                                            verticalAlignment=Alignment.CenterVertically,
                                            horizontalArrangement=Arrangement.spacedBy(5.dp,Alignment.CenterHorizontally)) {
                                            Text("抽查",fontSize=13.sp,fontWeight=FontWeight.Medium,color=Ink,maxLines=1)
                                            if(model.todayQuizCards==0)UnseenDot(Modifier.size(4.dp))
                                        }
                                    }
                                }
                            } else {
                                Spacer(Modifier.height(0.dp))
                            }
                        }
                    }
                    items(entries,key={it.stableKey}) {entry->
                        when(entry) {
                            is LibraryEntry.SeriesShelf -> {
                                val interaction=remember {MutableInteractionSource()};val pressed by interaction.collectIsPressedAsState()
                                val scale by animateFloatAsState(if(pressed).978f else 1f,if(LocalReduced.current)snap() else spring(1f,900f),label="series-pressure")
                                Row(Modifier.graphicsLayer {scaleX=scale;scaleY=scale}.clip(RoundedCornerShape(18.dp)).background(Surface)
                                    .clickable(interactionSource=interaction,indication=null,role=Role.Button,onClick={onToggleSeries(entry.id)})
                                    .then(if(isCurrentPage)Modifier.testTag("series-${entry.id}") else Modifier)
                                    .semantics {stateDescription=if(entry.expanded)"已展开 · ${entry.courses.size} 节" else "已折叠 · ${entry.courses.size} 节"}
                                    .fillMaxWidth().heightIn(min=90.dp).padding(10.dp),
                                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                                    SeriesStackedCover(entry.leadCourse,entry.courses.size,model.repository,112.dp,70.dp)
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                            Text(entry.title,fontSize=17.sp,lineHeight=23.sp,fontWeight=FontWeight.Medium,color=Ink,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                            if(entry.unseenCount>0)UnseenDot()
                                        }
                                        Text(seriesShortSubtitle(entry.leadCourse),fontSize=12.sp,lineHeight=18.sp,color=Muted,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,modifier=Modifier.padding(top=4.dp))
                                    }
                                    SeriesChevron(entry.expanded,Muted,Modifier.padding(end=6.dp))
                                }
                            }
                            is LibraryEntry.CourseItem -> {
                                val course=entry.course
                                val interaction=remember {MutableInteractionSource()};val pressed by interaction.collectIsPressedAsState()
                                val scale by animateFloatAsState(if(pressed).978f else 1f,if(LocalReduced.current)snap() else spring(1f,900f),label="card-pressure")
                                val practicedMs=overview.byCourse[course.id]?:0L
                                val cardShape=if(entry.inSeries)RoundedCornerShape(topStart=10.dp,bottomStart=10.dp,topEnd=18.dp,bottomEnd=18.dp) else RoundedCornerShape(18.dp)
                                // Only attach SharedTransitionLayout bounds/elements to the single active or transitioning course,
                                // preventing 10+ cards from triggering Lookahead measure/layout passes on every horizontal tab swipe.
                                val attachShared=isCurrentPage&&course.id==activeSharedCourseId
                                val baseMod=if(attachShared)with(shared){containerModifier(course,visibility)} else Modifier
                                val railMod=if(entry.inSeries)Modifier.padding(start=10.dp).drawBehind {
                                    drawRect(accentRail,topLeft=Offset.Zero,size=Size(2.dp.toPx(),size.height))
                                } else Modifier
                                Row(railMod.then(baseMod).graphicsLayer {scaleX=scale;scaleY=scale}.clip(cardShape).background(if(activeCourse==course.id)Tint else Surface)
                                    .then(if(attachShared)with(shared){Modifier.skipToLookaheadSize()} else Modifier)
                                    .clickable(interactionSource=interaction,indication=null,role=Role.Button,onClick={onOpenCourse(course)})
                                    .then(if(isCurrentPage)Modifier.testTag("course-${course.id}") else Modifier)
                                    .semantics {stateDescription=if(activeCourse==course.id)"当前播放 · ${course.seconds} 秒 · ${course.count} 句" else "${course.seconds} 秒 · ${course.count} 句"}
                                    .fillMaxWidth().heightIn(min=90.dp).padding(10.dp),
                                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                                    Box {
                                        Cover(course,model.repository,(if(attachShared)with(shared){coverModifier(course,visibility)} else Modifier).size(112.dp,70.dp),sharedCoverBadge,tagged=isCurrentPage)
                                        if(model.loadingId==course.id)CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp),color=Color.White,strokeWidth=2.dp)
                                    }
                                    Column(Modifier.weight(1f)) {
                                        CourseTitle(course,if(attachShared)with(shared){titleModifier(course,visibility)} else Modifier,tagged=isCurrentPage,unseen=entry.unseen)
                                        val meta=if(practicedMs>=60_000L)"${course.label} · ${course.count} 句 · 已练 ${studyDuration(practicedMs)}" else "${course.label} · ${course.count} 句"
                                        Text(meta,fontSize=12.sp,lineHeight=18.sp,color=Muted,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,modifier=Modifier.padding(top=4.dp))
                                    }
                                }
                            }
                        }
                    }
                    if(entries.isEmpty())item(span={GridItemSpan(maxLineSpan)}){Text("该分类暂无课程。",color=Muted)}
                }
            }
        }
        // Unified Home Header glides off 1:1 with Page 1 when swiping right into standalone Quiz,
        // and stays rock-solid pinned across the 4 course categories (Pages 1..4).
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged {headerHeightPx=it.height}
                .graphicsLayer {
                    val pos=pagerState.currentPage+pagerState.currentPageOffsetFraction
                    val slideOut=(1f-pos).coerceIn(0f,1f)
                    translationX=slideOut*size.width
                    translationY=72.dp.toPx()*refreshState.distanceFraction
                }
                .background(Backdrop)
                .then(if(pagerState.settledPage==0)Modifier.clearAndSetSemantics {} else Modifier)
                .padding(horizontal=sidePad)
                .padding(top=10.dp)
        ) {
            val todayLabel=when {
                todayMs>0L->"今日 ${studyDuration(todayMs)}"
                overview.pendingTodayAudioMs>0L->"今日 ${overview.pendingTodayAudioMs/1000} 秒"
                else->""
            }
            val statusLabel=todayLabel.ifEmpty {"学习记录"}
            val statusColor=if(todayMs>0L)Accent else Muted
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Text("拾句",fontSize=28.sp,fontWeight=FontWeight.Medium,color=Ink,modifier=Modifier.weight(1f))
                HomeUpdateChip(model)
                Row(Modifier.heightIn(min=44.dp).clip(RoundedCornerShape(10.dp))
                    .clickable(interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.Button,onClick=records)
                    .semantics(mergeDescendants=true){contentDescription="学习记录"}
                    .padding(start=10.dp,end=2.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                    Text(statusLabel,fontSize=12.sp,fontWeight=if(todayMs>0L)FontWeight.Medium else FontWeight.Normal,color=statusColor,
                        modifier=if(todayLabel.isNotEmpty())Modifier.testTag("home-today-status") else Modifier)
                    Text("›",fontSize=15.sp,color=statusColor.copy(alpha=.65f))
                }
            }
            LibraryCategoryTabs(
                pagerState=pagerState,
                pageOffset=1,
                onSelect={idx->scope.launch {
                    val target=idx+1
                    if(reduced)pagerState.scrollToPage(target)
                    else pagerState.animateScrollToPage(target,animationSpec=spring(dampingRatio=.88f,stiffness=420f))
                }},
                modifier=Modifier.padding(top=2.dp)
            )
        }
        if(pagerState.settledPage>=1) {
            RefreshIndicator(refreshState,refreshing,refreshComplete,Modifier.align(Alignment.TopCenter))
        }
    }
}
@Composable internal fun RefreshIndicator(motion: RefreshMotion,refreshing: Boolean,complete: Boolean,modifier: Modifier) {
    val reduced=LocalReduced.current
    val accent=Accent;val track=LocalPracticePalette.current.track
    var spin by remember {mutableFloatStateOf(0f)}
    LaunchedEffect(refreshing,reduced){
        if(refreshing&&!reduced){
            var last=0L
            while(true)withFrameNanos {now->if(last!=0L)spin=(spin+(now-last)/1_000_000_000f*240f)%360f;last=now}
        }
    }
    Canvas(modifier.padding(top=18.dp).size(24.dp).graphicsLayer {
        val amount=motion.distanceFraction.coerceIn(0f,1f)
        alpha=amount;translationY=motion.distanceFraction*12.dp.toPx()
        scaleX=.8f+.2f*amount;scaleY=scaleX
    }.semantics {if(refreshing)contentDescription="正在更新课程"}) {
        val inset=3.dp.toPx();val diameter=size.width-inset*2
        if(complete){
            drawLine(accent,Offset(size.width*.24f,size.height*.52f),Offset(size.width*.44f,size.height*.7f),2.dp.toPx(),StrokeCap.Round)
            drawLine(accent,Offset(size.width*.44f,size.height*.7f),Offset(size.width*.78f,size.height*.3f),2.dp.toPx(),StrokeCap.Round)
        }else {
            drawCircle(track,radius=diameter/2,style=Stroke(1.5.dp.toPx()))
            rotate(if(refreshing)spin else motion.distanceFraction*100f){
                drawArc(accent,-90f,if(refreshing)100f else 290f*motion.distanceFraction.coerceIn(0f,1f),false,
                    topLeft=Offset(inset,inset),size=Size(diameter,diameter),style=Stroke(1.8.dp.toPx(),cap=StrokeCap.Round))
            }
        }
    }
}
private fun formatSpeed(speed: Float): String = when {
    kotlin.math.abs(speed - .65f) < .01f -> "0.65"
    kotlin.math.abs(speed - .8f) < .01f -> "0.8"
    else -> "1.0"
}

@Composable internal fun BookmarkIcon(saved: Boolean,modifier: Modifier=Modifier) {
    val color=if(saved)Accent else Muted.copy(alpha=.45f)
    Box(modifier.size(16.dp).drawWithCache {
        val w=size.width;val h=size.height
        val path=Path().apply {
            moveTo(w*.22f,h*.14f);lineTo(w*.78f,h*.14f);lineTo(w*.78f,h*.88f)
            lineTo(w*.5f,h*.67f);lineTo(w*.22f,h*.88f);close()
        }
        val stroke=Stroke(1.5.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round)
        onDrawBehind {
            drawPath(path,color,style=if(saved)androidx.compose.ui.graphics.drawscope.Fill else stroke)
        }
    })
}

@Composable private fun LessonScreen(model: PracticeModel,open: OpenLesson,shared: SharedTransitionScope,visibility: AnimatedVisibilityScope) {
    val reduced=LocalReduced.current
    val corner by visibility.transition.animateDp(transitionSpec={if(reduced)snap() else tween(360,easing=LinearEasing)},label="course-corner") {if(it==EnterExitState.Visible)0.dp else 18.dp}
    val badge=coverBadge(visibility,false)
    val configuration=LocalConfiguration.current
    Box(with(shared){containerModifier(open.course,visibility)}.testTag("lesson").clip(RoundedCornerShape(corner)).background(Backdrop)
        .then(with(shared){Modifier.skipToLookaheadSize()}).fillMaxSize()) {
        LessonDialogueContent(
            model=model,
            open=open,
            paneWidthDp=configuration.screenWidthDp,
            showBack=true,
            coverBadgeState=badge,
            headerCoverModifier={headerVisible->if(headerVisible&&open.course.id!=PHRASEBOOK_COURSE_ID)with(shared){coverModifier(open.course,visibility)} else Modifier},
            headerTitleModifier={headerVisible->if(headerVisible&&open.course.id!=PHRASEBOOK_COURSE_ID)with(shared){titleModifier(open.course,visibility)} else Modifier}
        )
    }
}

@Composable internal fun LessonDialogueContent(
    model: PracticeModel,
    open: OpenLesson,
    paneWidthDp: Int,
    showBack: Boolean=true,
    coverBadgeState: State<Float> = remember {mutableFloatStateOf(0f)},
    headerCoverModifier: @Composable (Boolean)->Modifier = {Modifier},
    headerTitleModifier: @Composable (Boolean)->Modifier = {Modifier}
) {
    val selected by remember(model){derivedStateOf {model.playbackUi.selected}}
    // Restore before the first measure; entry must not reveal the header then scroll away.
    val entrySelected=remember(open.course.id){selected}
    val list=androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex=if(entrySelected==0)0 else entrySelected+1)
    var focusLine by remember(open.course.id){mutableStateOf<Triple<Int,Int,Int>?>(null)}
    val playing by remember(model){derivedStateOf {model.playbackUi.running&&!model.playbackUi.paused}}
    val dragging by list.interactionSource.collectIsDraggedAsState()
    var peekedId by remember(open.course.id,model.readingMode){mutableStateOf<Int?>(null)}
    LaunchedEffect(selected){peekedId=null}
    val coverEnd=with(LocalDensity.current){110.dp.roundToPx()}
    // Reserve the floating quick settings + player, independently of list padding.
    val followInset=with(LocalDensity.current){156.dp.roundToPx()}
    val density=LocalDensity.current
    val configuration=LocalConfiguration.current
    val readingSidePad=readingColumnPadding(paneWidthDp)
    val tailSpace=maxOf(configuration.screenHeightDp.dp*.38f,160.dp)+156.dp
    val headerVisible by remember(list,coverEnd){derivedStateOf {list.firstVisibleItemIndex==0&&list.firstVisibleItemScrollOffset<coverEnd}}
    val reduced=LocalReduced.current
    var followSuspended by remember(open.course.id){mutableStateOf(false)}
    var followResumeTick by remember(open.course.id){mutableIntStateOf(0)}
    LaunchedEffect(open.course.id,followSuspended,playing,dragging) {
        if(followSuspended&&playing&&!dragging) {
            snapshotFlow {list.isScrollInProgress}.first {!it}
            delay(READING_FOLLOW_IDLE_RESUME_MS)
            if(followSuspended&&playing&&!dragging) {
                followSuspended=false
                followResumeTick++
            }
        }
    }
    LaunchedEffect(open.course.id,reduced) {
        var previous: ReadingFollowRequest?=null
        var armed=false
        snapshotFlow {ReadingFollowRequest(selected,playing,model.mediaTaskId,dragging,if(playing)focusLine?.takeIf {it.first==selected}?.let {it.second to it.third} else null,followResumeTick)}.collectLatest {request->
            val old=previous;previous=request
            if(request.dragging)followSuspended=true
            if(old==null)return@collectLatest // Keep restored entry in its very first layout.
            val explicitSelection=request.task!=old.task
            val resumedFromIdle=request.resumeTick!=old.resumeTick
            if(request.selected!=old.selected||explicitSelection||resumedFromIdle||request.playing&&!old.playing)armed=true
            if(explicitSelection||request.playing&&!old.playing)followSuspended=false
            if(!armed||(!request.playing&&!explicitSelection)||followSuspended||request.dragging)return@collectLatest
            snapshotFlow {list.layoutInfo.totalItemsCount}.first {it>request.selected+1}
            val layout=list.layoutInfo
            val viewport=(layout.viewportEndOffset-layout.viewportStartOffset-followInset).toFloat()
            val item=layout.visibleItemsInfo.firstOrNull {it.index==request.selected+1}
            if(item==null){
                val offset=-(viewport*.38f).toInt()
                if(reduced)list.scrollToItem(request.selected+1,offset) else list.animateScrollToItem(request.selected+1,offset)
                val settledLayout=list.layoutInfo
                val settledItem=settledLayout.visibleItemsInfo.firstOrNull {it.index==request.selected+1}
                if(settledItem!=null&&!request.dragging){
                    val inset=with(density){18.dp.toPx()}
                    val focus=request.focus
                    val adjust=readingCenterDelta((settledItem.offset-settledLayout.viewportStartOffset).toFloat(),settledItem.size.toFloat(),viewport,
                        focus?.first?.plus(inset)?:inset,focus?.second?.plus(inset)?:minOf(settledItem.size.toFloat(),inset+with(density){34.dp.toPx()}))
                    if(kotlin.math.abs(adjust)>6f){
                        if(reduced)list.scroll {scrollBy(adjust)} else list.animateScrollBy(adjust,spring(1f,260f))
                    }
                }
            }else{
                val inset=with(density){18.dp.toPx()}
                val focus=request.focus
                val top=(item.offset-layout.viewportStartOffset).toFloat()
                val fTop=focus?.first?.plus(inset)?:inset
                val fBottom=focus?.second?.plus(inset)?:minOf(item.size.toFloat(),inset+with(density){34.dp.toPx()})
                val delta=if(resumedFromIdle) readingCenterDelta(top,item.size.toFloat(),viewport,fTop,fBottom)
                    else readingFollowDelta(top,item.size.toFloat(),viewport,fTop,fBottom)
                if(kotlin.math.abs(delta)>.5f){if(reduced)list.scroll {scrollBy(delta)} else list.animateScrollBy(delta,spring(1f,240f))}
            }
        }
    }
    val handoff=remember(open){Animatable(if(model.inlineCourseId==open.course.id&&!reduced)0f else 1f)}
    LaunchedEffect(open,reduced){if(reduced)handoff.snapTo(1f) else handoff.animateTo(1f,spring(1f,700f))}
    val handoffDistance=with(LocalDensity.current){8.dp.toPx()}
    val isPhrasebook=open.course.id==PHRASEBOOK_COURSE_ID
    val lessonExpressions=remember(open.lesson){open.lesson.groups.flatMap {g->g.expressions.map {g.id to it}}}
    LazyColumn(state=list,modifier=Modifier.fillMaxSize().graphicsLayer {alpha=.65f+.35f*handoff.value;translationY=handoffDistance*(1f-handoff.value)}.testTag("dialogue-list").semantics {this[ReadingFirstItemKey]=list.firstVisibleItemIndex;this[ReadingFirstOffsetKey]=list.firstVisibleItemScrollOffset},contentPadding=PaddingValues(readingSidePad,12.dp,readingSidePad,tailSpace),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            item(key="header") {
                Column(Modifier.padding(bottom=10.dp)) {
                    if(showBack) {
                        val backColor=Ink
                        Row(Modifier.heightIn(min=48.dp)
                            .clickable(interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.Button,onClick=model::leaveReading)
                            .semantics {contentDescription="返回课程"},verticalAlignment=Alignment.CenterVertically) {
                            Box(Modifier.size(12.dp,21.dp).drawWithCache {
                                val stroke=Stroke(1.7.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round)
                                val path=Path().apply {moveTo(size.width*.72f,size.height*.25f);lineTo(size.width*.12f,size.height*.5f);lineTo(size.width*.72f,size.height*.75f)}
                                onDrawBehind {drawPath(path,backColor,style=stroke)}
                            })
                            Text("课程",fontSize=13.sp,color=Muted,modifier=Modifier.padding(start=6.dp))
                        }
                    }
                    Row(Modifier.padding(top=if(showBack)2.dp else 8.dp,bottom=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        if(isPhrasebook) {
                            Box(Modifier.size(76.dp,50.dp).clip(RoundedCornerShape(12.dp)).background(Tint),contentAlignment=Alignment.Center) {
                                BookmarkIcon(true)
                            }
                        } else {
                            Cover(open.course,model.repository,headerCoverModifier(headerVisible).size(76.dp,50.dp),coverBadgeState)
                        }
                        Column(Modifier.weight(1f)) {
                            CourseTitle(open.course,headerTitleModifier(headerVisible))
                            Text(open.course.label,fontSize=12.sp,color=Muted)
                        }
                        if(open.course.sourceUrl.isNotBlank()) {
                            val context=LocalContext.current
                            GlyphButton("打开原视频","external",{runCatching {context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(open.course.sourceUrl)))}},edge=Alignment.CenterEnd)
                        }
                    }
                    if(lessonExpressions.isNotEmpty()&&!isPhrasebook) {
                        LessonExpressionsCard(
                            courseId=open.course.id,
                            items=lessonExpressions,
                            activeSentenceId=selected,
                            onSelectSentence={model.start(it)},
                            modifier=Modifier.padding(bottom=4.dp)
                        )
                    }
                }
            }
            items(open.lesson.groups,key={it.id}) {sentence ->
                val active=sentence.id==selected
                val background=key(LocalPracticePalette.current){animateColorAsState(if(active)Tint else Surface,if(reduced)snap() else tween(220),label="sentence-focus")}
                val originCourseId=sentence.originCourseId?:open.course.id
                val originSentenceId=sentence.originSentenceId
                val saved=model.isSaved(originCourseId,originSentenceId)
                val reflex=model.reflex
                val reflexRevealed=active&&model.playbackUi.running&&!model.playbackUi.prompting
                val showReflexAnswer=reflexRevealed||peekedId==sentence.id
                val expandEnter=if(reduced)EnterTransition.None else expandVertically(spring(1f,520f))+fadeIn(tween(160))
                val expandExit=if(reduced)ExitTransition.None else shrinkVertically(tween(160))+fadeOut(tween(100))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).drawBehind {drawRect(background.value)}
                    .clickable(role=Role.Button,onClick={model.start(sentence.id)}).semantics {contentDescription="第 ${sentence.id+1} 句";stateDescription=if(active&&playing)"正在播放" else if(active)"当前句" else ""}
                    .testTag("sentence-${sentence.id}").padding(start=16.dp,end=6.dp,top=18.dp,bottom=18.dp)) {
                    Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Text("%02d".format(sentence.id+1),fontSize=11.sp,style=TextStyle(fontFeatureSettings="tnum"),color=if(active)Accent else Muted,modifier=Modifier.width(22.dp).padding(top=6.dp))
                        Column(Modifier.weight(1f)) {
                            if(isPhrasebook&&sentence.originCourseTitle.isNotEmpty()) {
                                Text(sentence.originCourseTitle,fontSize=10.sp,color=Muted,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,modifier=Modifier.padding(bottom=4.dp))
                            }
                            val hasPronunciation=model.cues&&(sentence.spoken.isNotEmpty()||sentence.cues.isNotEmpty())
                            val cuesExpanded=active&&hasPronunciation&&model.isSentenceCuesExpanded(sentence.id)
                            val hasFooter=sentence.expressions.isNotEmpty()||hasPronunciation
                            if(!reflex) {
                                ReadingText(sentence,active,{model.liveSource},reduced,onFocusLine=if(active)({top,bottom->focusLine=Triple(sentence.id,top,bottom)}) else null)
                                if(model.translation&&sentence.translation.isNotEmpty()) {
                                    Text(sentence.translation,fontSize=13.5.sp,lineHeight=21.sp,color=Muted,modifier=Modifier.padding(top=8.dp))
                                }
                                AnimatedVisibility(active&&hasFooter,enter=expandEnter,exit=expandExit) {
                                    Row(Modifier.fillMaxWidth().padding(top=10.dp),verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                        Box(Modifier.weight(1f)) {
                                            if(sentence.expressions.isNotEmpty()) {
                                                InlineSentenceExpressions(sentence.expressions,sentence.id)
                                            }
                                        }
                                        if(hasPronunciation) {
                                            Text(
                                                text=if(cuesExpanded)"收起 ▴" else "发音提示 ▾",
                                                fontSize=11.sp,
                                                lineHeight=18.sp,
                                                color=Muted,
                                                modifier=Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable(interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.Button,onClick={model.toggleSentenceCues(sentence.id)})
                                                    .testTag("cue-toggle-${sentence.id}")
                                                    .semantics {stateDescription=if(cuesExpanded)"已展开" else "已收起"}
                                                    .padding(horizontal=8.dp,vertical=4.dp)
                                            )
                                        }
                                    }
                                }
                                AnimatedVisibility(cuesExpanded,enter=expandEnter,exit=expandExit) {
                                    PronunciationFootnote(sentence.spoken,sentence.cues,sentence.id,Modifier.padding(top=10.dp))
                                }
                            } else {
                                Text(sentence.translation.ifEmpty {"先听原声并尝试脱口而出"},fontSize=17.sp,lineHeight=26.sp,color=if(active)Ink else Muted)
                                AnimatedVisibility(showReflexAnswer,enter=expandEnter,exit=expandExit) {
                                    Column(Modifier.padding(top=10.dp).testTag("reflex-answer-${sentence.id}")) {
                                        ReadingText(sentence,active,{model.liveSource},reduced,onFocusLine=if(active)({top,bottom->focusLine=Triple(sentence.id,top,bottom)}) else null)
                                        if(hasFooter) {
                                            Row(Modifier.fillMaxWidth().padding(top=10.dp),verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                                Box(Modifier.weight(1f)) {
                                                    if(sentence.expressions.isNotEmpty()) {
                                                        InlineSentenceExpressions(sentence.expressions,sentence.id)
                                                    }
                                                }
                                                if(hasPronunciation) {
                                                    Text(
                                                        text=if(cuesExpanded)"收起 ▴" else "发音提示 ▾",
                                                        fontSize=11.sp,
                                                        lineHeight=18.sp,
                                                        color=Muted,
                                                        modifier=Modifier
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .clickable(interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.Button,onClick={model.toggleSentenceCues(sentence.id)})
                                                            .testTag("cue-toggle-${sentence.id}")
                                                            .semantics {stateDescription=if(cuesExpanded)"已展开" else "已收起"}
                                                            .padding(horizontal=8.dp,vertical=4.dp)
                                                    )
                                                }
                                            }
                                        }
                                        AnimatedVisibility(cuesExpanded,enter=expandEnter,exit=expandExit) {
                                            PronunciationFootnote(sentence.spoken,sentence.cues,sentence.id,Modifier.padding(top=10.dp))
                                        }
                                        if(!reflexRevealed&&peekedId==sentence.id) {
                                            Text("收起原文",fontSize=11.sp,color=Accent,modifier=Modifier.padding(top=8.dp)
                                                .clickable(interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.Button,onClick={peekedId=null})
                                                .testTag("peek-${sentence.id}"))
                                        }
                                    }
                                }
                                if(!showReflexAnswer&&active) {
                                    Text("看原文",fontSize=11.sp,color=Accent,modifier=Modifier.padding(top=8.dp)
                                        .clickable(interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.Button,onClick={peekedId=sentence.id})
                                        .testTag("peek-${sentence.id}"))
                                }
                            }
                        }
                        val showBookmark=active||saved
                        val bookmarkAlpha=animateFloatAsState(if(active)1f else if(saved).55f else 0f,if(reduced)snap() else tween(180),label="bookmark-focus")
                        Box(Modifier.size(40.dp,48.dp)
                            .then(if(showBookmark)Modifier.clickable(interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.Checkbox,onClick={model.toggleSave(originCourseId,originSentenceId)})
                                .testTag("save-${sentence.id}")
                                .semantics {contentDescription=if(saved)"取消收藏第 ${sentence.id+1} 句" else "收藏第 ${sentence.id+1} 句";stateDescription=if(saved)"已收藏" else "未收藏"}
                            else Modifier.clearAndSetSemantics {}),
                            contentAlignment=Alignment.TopEnd) {
                            BookmarkIcon(saved,Modifier.padding(top=4.dp,end=10.dp).graphicsLayer {alpha=bookmarkAlpha.value})
                        }
                    }
                }
            }
        }
}
@Composable private fun ModeRoller(drill: Boolean,onChange: (Boolean)->Unit,interactive: Boolean=true) {
    val reduced=LocalReduced.current
    val interaction=remember {MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    var step by remember {mutableIntStateOf(if(drill)1 else 0)}
    val roll=remember {Animatable(step.toFloat())}
    LaunchedEffect(drill){if((step%2==1)!=drill)step++}
    LaunchedEffect(step,reduced){if(reduced)roll.snapTo(step.toFloat()) else roll.animateTo(step.toFloat(),spring(1f,650f,visibilityThreshold=.002f))}
    val pressure=animateFloatAsState(if(pressed).96f else 1f,if(reduced)snap() else spring(1f,900f),label="mode-pressure")
    val measurer=rememberTextMeasurer()
    val textStyle=TextStyle(fontSize=13.sp,fontWeight=FontWeight.Medium,color=Accent)
    val original=remember(measurer,textStyle){measurer.measure(AnnotatedString("原句"),style=textStyle)}
    val practice=remember(measurer,textStyle){measurer.measure(AnnotatedString("复读"),style=textStyle)}
    val windowHeight=with(LocalDensity.current){maxOf(original.size.height,practice.size.height).toDp().coerceAtLeast(20.dp)}
    Box(Modifier.width(52.dp).heightIn(min=48.dp)
        .then(if(interactive)Modifier.clickable(interactionSource=interaction,indication=null,role=Role.Button,onClick={step++;onChange(!drill)}) else Modifier.clearAndSetSemantics {})
        .testTag("mode-toggle").semantics {contentDescription="切换播放模式";stateDescription=if(drill)"复读" else "原句";this[ModeRollPositionKey]=roll.value},contentAlignment=Alignment.Center) {
        Canvas(Modifier.fillMaxWidth().height(windowHeight).clipToBounds().graphicsLayer {scaleX=pressure.value;scaleY=pressure.value}) {
            val position=roll.value
            val base=kotlin.math.floor(position).toInt()
            val fraction=position-base
            fun label(index: Int,offset: Float,opacity: Float){
                val layout=if(index%2==0)original else practice
                drawText(layout,topLeft=Offset((size.width-layout.size.width)/2,(size.height-layout.size.height)/2+offset),alpha=opacity)
            }
            label(base,fraction*size.height,1f-fraction*.6f)
            label(base+1,(fraction-1f)*size.height,.4f+fraction*.6f)
        }
    }
}
@Composable private fun TransportProgressFill(model: PracticeModel,modifier: Modifier) {
    val taskProgress=model.liveTaskProgress?:return
    val style=LocalMaterialStyle.current
    val accent=Accent
    val progress=animateFloatAsState(taskProgress,if(LocalReduced.current||taskProgress==0f)snap() else tween(45,easing=LinearEasing),label="transport-light")
    Box(modifier.drawWithCache {
        val colors=if(style.highContrast)listOf(accent.copy(alpha=.12f),accent.copy(alpha=.12f)) else listOf(accent.copy(alpha=.025f),Color(0xff69b5ff).copy(alpha=.18f))
        val brush=Brush.horizontalGradient(colors)
        onDrawBehind {drawRect(brush,size=androidx.compose.ui.geometry.Size(size.width*progress.value,size.height))}
    })
}
@Composable private fun WaitCaption(model: PracticeModel,p: PlaybackUi) {
    val reduced=LocalReduced.current
    val visible=p.running&&p.waiting&&(p.prompting||model.shadow)
    val highlight=p.running&&p.waiting&&p.prompting
    Box(Modifier.height(20.dp),contentAlignment=Alignment.BottomCenter) {
        androidx.compose.animation.AnimatedVisibility(visible,enter=if(reduced)EnterTransition.None else fadeIn(tween(160)),exit=if(reduced)ExitTransition.None else fadeOut(tween(120))) {
            val text=if(p.prompting)"先试着说出英文 · %.1f 秒".format(model.liveWaitSeconds) else "跟读 · %.1f 秒".format(model.liveWaitSeconds)
            Text(text,fontSize=11.sp,color=if(highlight)Accent else Muted)
        }
    }
}
@Composable internal fun Transport(model: PracticeModel,settings: ()->Unit,modifier: Modifier,interactive: Boolean=true,home: Boolean=false) {
    val p=model.playbackUi
    val previousCourse by remember(model){derivedStateOf {model.canChangeCourse(-1)}}
    val nextCourse by remember(model){derivedStateOf {model.canChangeCourse(1)}}
    val backdrop=Backdrop
    var loopExpanded by remember {mutableStateOf(false)}
    val reduced=LocalReduced.current
    // Navigation closes transient choices; returning never resurrects an open tray.
    LaunchedEffect(interactive,home){loopExpanded=false}
    androidx.activity.compose.BackHandler(enabled=loopExpanded&&interactive){loopExpanded=false}
    Box(modifier.fillMaxWidth().drawWithCache {
        val fadeHeight=44.dp.toPx().coerceAtMost(size.height)
        val startY=size.height-fadeHeight
        val brush=Brush.verticalGradient(0f to Color.Transparent,.45f to backdrop.copy(alpha=.78f),1f to backdrop,startY=startY,endY=size.height)
        onDrawBehind {drawRect(brush,topLeft=Offset(0f,startY),size=Size(size.width,fadeHeight))}
    }.padding(horizontal=16.dp).padding(bottom=16.dp),contentAlignment=Alignment.BottomCenter) {
    Column(Modifier.widthIn(max=360.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        // Choices grow upwards from the dock, leaving the transport under the finger.
        // This opaque tray adds no filtered pixels to the glass surface below.
        AnimatedVisibility(loopExpanded&&interactive,
            enter=if(reduced)EnterTransition.None else expandVertically(spring(1f,520f),expandFrom=Alignment.Bottom)+fadeIn(tween(160)),
            exit=if(reduced)ExitTransition.None else shrinkVertically(spring(1f,520f),shrinkTowards=Alignment.Bottom)+fadeOut(tween(100))) {
            LoopChoices(model,enabled=loopExpanded&&interactive,onChoose={loopExpanded=false})
        }
        FrostedSurface(Modifier.fillMaxWidth().testTag("player-surface").semantics {model.liveTaskProgress?.let {progressBarRangeInfo=ProgressBarRangeInfo(it,0f..1f)}},radius=28.dp) {
            TransportProgressFill(model,Modifier.matchParentSize())
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                TransportHeader(model,interactive,home,loopExpanded){loopExpanded=!loopExpanded}
                Row(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=4.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                    GlyphButton("上一句","previous",model::previous,enabled=p.selected>0,longClick=if(previousCourse)({model.changeCourse(-1)}) else null,longLabel="上一课",interactive=interactive)
                    GlyphButton(if(p.running&&!p.paused)"暂停" else "播放",if(p.running&&!p.paused)"pause" else "play",model::toggle,interactive=interactive)
                    GlyphButton("下一句","next",model::next,enabled=p.selected<(model.opened?.lesson?.groups?.lastIndex?:0),longClick=if(nextCourse)({model.changeCourse(1)}) else null,longLabel="下一课",interactive=interactive)
                    ModeRoller(model.drill,model::updateDrill,interactive)
                    GlyphButton("练习设置","more",{loopExpanded=false;settings()},interactive=interactive)
                }
            }
        }
        // Reserve the caption slot so each repeat gap cannot lift/drop the dock.
        WaitCaption(model,p)
    }
    }
}
@Composable private fun SettingsSheet(model: PracticeModel,systemContrast: Boolean,sheet: SheetState,measure: (Float)->Unit,dismiss: ()->Unit,generalOnly: Boolean=false) {
    val scope=rememberCoroutineScope()
    val close: ()->Unit={scope.launch {sheet.hide();dismiss()};Unit}
    var moreExpanded by rememberSaveable {mutableStateOf(false)}
    val moreRotation=animateFloatAsState(if(moreExpanded)90f else 0f,if(LocalReduced.current)snap() else spring(1f,600f),label="more-settings-chevron")
    ModalBottomSheet(onDismissRequest=dismiss,modifier=Modifier.onSizeChanged {measure(it.height.toFloat())}.testTag("settings-sheet"),sheetMaxWidth=560.dp,containerColor=Color.Transparent,scrimColor=if(LocalPracticePalette.current.dark)Color.Black.copy(alpha=.4f) else Color(0xff172539).copy(alpha=.16f),dragHandle=null,sheetState=sheet) {
        FrostedSurface(Modifier.fillMaxWidth(),radius=28.dp,weight=SurfaceWeight.Panel) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=24.dp).padding(top=12.dp,bottom=24.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom=14.dp).size(28.dp,3.dp).clip(RoundedCornerShape(2.dp)).background(Muted.copy(alpha=.3f)))
            Row(Modifier.fillMaxWidth().padding(bottom=8.dp),verticalAlignment=Alignment.CenterVertically){Text(if(generalOnly)"设置" else "练习设置",fontSize=17.sp,fontWeight=FontWeight.Medium,modifier=Modifier.weight(1f));GlyphButton("关闭设置","close",close,edge=Alignment.CenterEnd)}
            if(!generalOnly) {
            if(model.drill)RepeatSetting(model)
            SpeedSetting(model)
            Setting("留白跟读",model.shadow,model::updateShadow)
            if(model.shadow){Row(Modifier.fillMaxWidth().padding(vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf(1f,1.5f,2f).forEach {factor->Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if(model.gap==factor)Tint else Color.Transparent)
                    .selectable(model.gap==factor,interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.RadioButton,onClick={model.updateGap(factor)}).heightIn(min=48.dp).padding(12.dp),contentAlignment=Alignment.Center){Text("${factor}×",fontSize=13.sp,color=if(model.gap==factor)Accent else Muted)}
            }}}
            Setting("发音提示",model.cues,model::updateCues)
            Text("长按上一句／下一句可切换课程",fontSize=11.sp,color=Muted,modifier=Modifier.padding(top=8.dp,bottom=4.dp))
            Row(Modifier.fillMaxWidth().heightIn(min=56.dp).clickable(interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.Button,onClick={moreExpanded=!moreExpanded}).testTag("more-settings").semantics {stateDescription=if(moreExpanded)"已展开" else "已收起"},verticalAlignment=Alignment.CenterVertically) {
                Text("更多设置",fontSize=15.sp,modifier=Modifier.weight(1f))
                if(model.hasAppUpdate&&!moreExpanded)UnseenDot(Modifier.padding(end=8.dp))
                Text("›",color=Muted,modifier=Modifier.graphicsLayer {rotationZ=moreRotation.value})
            }
            }
            AnimatedVisibility(generalOnly||moreExpanded,enter=if(LocalReduced.current)EnterTransition.None else expandVertically(spring(1f,600f))+fadeIn(tween(120)),exit=if(LocalReduced.current)ExitTransition.None else shrinkVertically(tween(160))+fadeOut(tween(100))) {
                Column(Modifier.testTag("inline-preferences")) {
                    if(generalOnly)Setting("发音提示",model.cues,model::updateCues)
                    AppearanceSetting(model,systemContrast)
                    CloudStudySetting(model)
                    AppUpdateSetting(model)
                    Setting("使用与错误诊断",model.telemetryEnabled,model::updateTelemetryEnabled)
                    Setting("120Hz 性能调试浮窗",model.perfOverlay,model::updatePerfOverlay)
                }
            }
        }
        }
    }
}
@Composable internal fun Setting(label: String,checked: Boolean,change: (Boolean)->Unit,enabled: Boolean=true) {
    val interaction=remember {MutableInteractionSource()}
    Row(Modifier.fillMaxWidth().heightIn(min=56.dp).testTag("setting-$label").toggleable(value=checked,interactionSource=interaction,indication=null,enabled=enabled,role=Role.Switch,onValueChange=change),verticalAlignment=Alignment.CenterVertically) {
        Text(label,fontSize=15.sp,modifier=Modifier.weight(1f));Switch(checked,onCheckedChange=null,enabled=enabled,colors=SwitchDefaults.colors(uncheckedTrackColor=LocalPracticePalette.current.track,uncheckedBorderColor=Color.Transparent,uncheckedThumbColor=if(LocalPracticePalette.current.dark)LocalPracticePalette.current.muted else Color.White))
    }
}
@Composable private fun SpeedSetting(model: PracticeModel) {
    Column(Modifier.padding(top=4.dp,bottom=6.dp).testTag("speed-setting")) {
        Text("播放倍速",fontSize=15.sp,modifier=Modifier.padding(bottom=8.dp))
        Row(Modifier.fillMaxWidth().selectableGroup(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            listOf(.65f,.8f,1f).forEach {rate->
                val chosen=kotlin.math.abs(model.speed-rate)<.01f
                Box(Modifier.weight(1f).heightIn(min=44.dp).clip(RoundedCornerShape(12.dp))
                    .background(if(chosen)Tint else Backdrop)
                    .selectable(chosen,interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.RadioButton,onClick={model.updateSpeed(rate)})
                    .testTag("speed-${formatSpeed(rate)}"),contentAlignment=Alignment.Center) {
                    Text("${formatSpeed(rate)}×",fontSize=14.sp,fontWeight=if(chosen)FontWeight.Medium else FontWeight.Normal,color=if(chosen)Accent else Muted)
                }
            }
        }
    }
}
@Composable private fun RepeatSetting(model: PracticeModel) {
    var expanded by rememberSaveable {mutableStateOf(false)}
    val reduced=LocalReduced.current
    val chevron=animateFloatAsState(if(expanded)90f else 0f,if(reduced)snap() else spring(1f,600f),label="repeat-chevron")
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min=56.dp).clip(RoundedCornerShape(12.dp))
            .clickable(interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.Button,onClick={expanded=!expanded}).testTag("repeat-setting")
            .semantics {stateDescription="${model.repeatCount} 次"},verticalAlignment=Alignment.CenterVertically) {
            Text("复读次数",fontSize=15.sp,modifier=Modifier.weight(1f))
            Text("${model.repeatCount}×",fontSize=14.sp,color=Accent,modifier=Modifier.padding(end=6.dp))
            Text("›",color=Muted,modifier=Modifier.graphicsLayer {rotationZ=chevron.value})
        }
        AnimatedVisibility(expanded,enter=if(reduced)EnterTransition.None else expandVertically(spring(1f,600f))+fadeIn(tween(120)),exit=if(reduced)ExitTransition.None else shrinkVertically(tween(160))+fadeOut(tween(100))) {
            Row(Modifier.fillMaxWidth().padding(bottom=8.dp).selectableGroup(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                (2..5).forEach {count ->
                    Box(Modifier.weight(1f).heightIn(min=48.dp).clip(RoundedCornerShape(12.dp))
                        .background(if(model.repeatCount==count)Tint else Color.Transparent)
                        .selectable(model.repeatCount==count,interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.RadioButton,onClick={model.updateRepeatCount(count);expanded=false})
                        .testTag("repeat-$count"),contentAlignment=Alignment.Center) {Text("${count}×",fontSize=14.sp,color=if(model.repeatCount==count)Accent else Muted)}
                }
            }
        }
    }
}
@Composable internal fun AppearanceSetting(model: PracticeModel,systemContrast: Boolean) {
    var expanded by rememberSaveable {mutableStateOf(false)}
    val chevron=animateFloatAsState(if(expanded)90f else 0f,if(LocalReduced.current)snap() else spring(1f,600f),label="appearance-chevron")
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min=56.dp).clickable(interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.Button,onClick={expanded=!expanded}).testTag("appearance-setting"),verticalAlignment=Alignment.CenterVertically) {
            Text("显示辅助",fontSize=15.sp,modifier=Modifier.weight(1f))
            Text(if(model.enhanceContrast||systemContrast)"高对比度" else if(model.reduceTransparency)"实色" else "自动",fontSize=12.sp,color=Muted,modifier=Modifier.padding(end=6.dp))
            Text("›",color=Muted,modifier=Modifier.graphicsLayer {rotationZ=chevron.value})
        }
        AnimatedVisibility(expanded,enter=if(LocalReduced.current)EnterTransition.None else expandVertically(spring(1f,600f))+fadeIn(tween(120)),exit=if(LocalReduced.current)ExitTransition.None else shrinkVertically(tween(140))+fadeOut(tween(100))) {
            Column {
                Setting("减少透明效果",model.reduceTransparency,model::updateReduceTransparency)
                Setting(if(systemContrast)"增强对比度 · 系统已启用" else "增强对比度",model.enhanceContrast||systemContrast,model::updateEnhanceContrast,enabled=!systemContrast)
            }
        }
    }
}
@Composable private fun AppUpdateSetting(model: PracticeModel) {
    val palette=LocalPracticePalette.current
    val context=LocalContext.current
    val state=model.appUpdateState
    Column(Modifier.fillMaxWidth().testTag("app-update-setting")) {
        Row(
            Modifier.fillMaxWidth().heightIn(min=56.dp)
                .clickable(
                    enabled=state !is AppUpdateState.Checking&&state !is AppUpdateState.Downloading,
                    interactionSource=remember {MutableInteractionSource()},
                    indication=null,
                    role=Role.Button,
                    onClick={
                        when(state) {
                            is AppUpdateState.Available -> model.downloadAndInstallAppUpdate()
                            is AppUpdateState.ReadyToInstall -> model.installReadyAppUpdate()
                            else -> model.checkForAppUpdate(explicit=true)
                        }
                    }
                ),
            verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text("应用版本",fontSize=15.sp,color=palette.ink)
                Text("当前 v${BuildConfig.VERSION_NAME}",fontSize=11.sp,color=palette.muted)
            }
            when(state) {
                is AppUpdateState.Idle -> Text("检查更新 ›",fontSize=12.sp,color=palette.muted)
                is AppUpdateState.Checking -> Text("检查中…",fontSize=12.sp,color=palette.muted)
                is AppUpdateState.UpToDate -> Text("已是最新",fontSize=12.sp,color=palette.muted)
                is AppUpdateState.Available -> {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                        UnseenDot(Modifier.size(5.dp))
                        Text("更新 v${state.release.version}",fontSize=13.sp,fontWeight=FontWeight.Medium,color=palette.accent)
                    }
                }
                is AppUpdateState.Downloading -> {
                    val pct=if(state.totalBytes>0L)((state.downloadedBytes*100L)/state.totalBytes).toInt().coerceIn(0,100) else 0
                    Text("下载中 $pct%",fontSize=12.sp,color=palette.accent,style=TextStyle(fontFeatureSettings="tnum"))
                }
                is AppUpdateState.ReadyToInstall -> Text("立即安装 v${state.release.version}",fontSize=13.sp,fontWeight=FontWeight.Medium,color=palette.accent)
                is AppUpdateState.Failed -> Text("重试",fontSize=12.sp,color=palette.accent)
            }
        }
        when(state) {
            is AppUpdateState.Available -> {
                if(state.release.notes.isNotBlank()) {
                    Text(state.release.notes,fontSize=11.sp,lineHeight=17.sp,color=palette.muted,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,modifier=Modifier.padding(bottom=8.dp))
                }
            }
            is AppUpdateState.Downloading -> {
                val frac=if(state.totalBytes>0L)(state.downloadedBytes.toFloat()/state.totalBytes.toFloat()).coerceIn(0f,1f) else 0f
                Box(Modifier.fillMaxWidth().padding(bottom=10.dp).height(3.dp).clip(RoundedCornerShape(999.dp)).background(palette.track).drawBehind {
                    val w=size.width*frac
                    if(w>0f)drawRoundRect(palette.accent,size=Size(w,size.height),cornerRadius=androidx.compose.ui.geometry.CornerRadius(size.height/2f))
                })
            }
            is AppUpdateState.Failed -> {
                Row(Modifier.fillMaxWidth().padding(bottom=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(state.message,fontSize=11.sp,color=palette.muted,modifier=Modifier.weight(1f))
                    Text(
                        "浏览器打开 ↗",
                        fontSize=11.sp,
                        color=palette.accent,
                        modifier=Modifier.clip(RoundedCornerShape(8.dp))
                            .clickable(interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.Button,onClick={
                                runCatching {context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(state.releaseUrl)))}
                            }).padding(horizontal=6.dp,vertical=4.dp)
                    )
                }
            }
            else -> {}
        }
    }
}
@Composable internal fun HomeUpdateChip(model: PracticeModel) {
    val state=model.appUpdateState
    val downloading=state is AppUpdateState.Downloading
    if(!model.hasAppUpdate&&!downloading)return
    val palette=LocalPracticePalette.current
    val label=when(state){
        is AppUpdateState.Downloading -> "更新中"
        is AppUpdateState.ReadyToInstall -> "安装新版"
        else -> "新版本"
    }
    Row(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(palette.selected)
            .clickable(
                enabled=!downloading,
                interactionSource=remember {MutableInteractionSource()},
                indication=null,
                role=Role.Button,
                onClick={
                    if(state is AppUpdateState.ReadyToInstall)model.installReadyAppUpdate()
                    else model.downloadAndInstallAppUpdate()
                }
            )
            .padding(horizontal=9.dp,vertical=5.dp)
            .testTag("home-update-chip"),
        verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(5.dp)
    ) {
        Box(Modifier.size(5.dp).clip(RoundedCornerShape(999.dp)).background(palette.accent))
        Text(label,fontSize=11.sp,lineHeight=14.sp,fontWeight=FontWeight.Medium,color=palette.accent,maxLines=1)
    }
}
@Composable internal fun NoticePill(model: PracticeModel,modifier: Modifier) {
    val banner=model.noticeBanner
    var last by remember {mutableStateOf(NoticeBanner(""))}
    SideEffect {if(banner!=null)last=banner}
    val shown=banner?:last
    val accessibility=LocalAccessibilityManager.current
    LaunchedEffect(banner){
        if(banner!=null){
            val base=banner.durationMs
            val duration=accessibility?.calculateRecommendedTimeoutMillis(base,containsIcons=true,containsText=true)?:base
            delay(duration)
            if(model.noticeBanner===banner)model.consumeMessage()
        }
    }
    val reduced=LocalReduced.current
    val palette=LocalPracticePalette.current
    val emerald=remember(palette.dark){if(palette.dark)Color(0xFF52C99E) else Color(0xFF228765)}
    val badgeColor=when(shown.kind){
        NoticeKind.SUCCESS,NoticeKind.SYNC -> emerald
        NoticeKind.UPDATE,NoticeKind.INFO -> palette.accent
        NoticeKind.ERROR -> palette.error
    }
    AnimatedVisibility(
        visible=banner!=null,
        modifier=modifier,
        enter=if(reduced)EnterTransition.None else fadeIn(tween(150))+slideInVertically(spring(dampingRatio=0.84f,stiffness=480f)){-it*2},
        exit=if(reduced)ExitTransition.None else fadeOut(tween(140))+slideOutVertically(tween(180)){-it*2}
    ) {
        FrostedSurface(
            Modifier
                .widthIn(max=340.dp)
                .clickable(
                    interactionSource=remember {MutableInteractionSource()},
                    indication=null,
                    role=Role.Button,
                    onClick={
                        val act=shown.onAction
                        model.consumeMessage()
                        act?.invoke()
                    }
                )
                .semantics {liveRegion=if(shown.kind==NoticeKind.ERROR)LiveRegionMode.Assertive else LiveRegionMode.Polite}
                .testTag("notice"),
            radius=999.dp,
            weight=SurfaceWeight.Chip
        ) {
            Row(
                Modifier.padding(start=12.dp,end=if(shown.actionLabel.isNotEmpty())10.dp else 14.dp,top=8.dp,bottom=8.dp),
                verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(8.dp)
            ) {
                Canvas(Modifier.size(22.dp)) {
                    drawCircle(badgeColor.copy(alpha=0.14f))
                    val stroke=Stroke(1.7.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round)
                    when(shown.kind){
                        NoticeKind.SUCCESS,NoticeKind.SYNC -> {
                            val p=Path().apply {
                                moveTo(size.width*0.28f,size.height*0.52f)
                                lineTo(size.width*0.44f,size.height*0.68f)
                                lineTo(size.width*0.73f,size.height*0.34f)
                            }
                            drawPath(p,badgeColor,style=stroke)
                        }
                        NoticeKind.UPDATE -> {
                            drawLine(badgeColor,Offset(size.width*0.5f,size.height*0.26f),Offset(size.width*0.5f,size.height*0.68f),1.7.dp.toPx(),StrokeCap.Round)
                            val p=Path().apply {
                                moveTo(size.width*0.33f,size.height*0.53f)
                                lineTo(size.width*0.5f,size.height*0.70f)
                                lineTo(size.width*0.67f,size.height*0.53f)
                            }
                            drawPath(p,badgeColor,style=stroke)
                        }
                        NoticeKind.ERROR -> {
                            drawLine(badgeColor,Offset(size.width*0.5f,size.height*0.28f),Offset(size.width*0.5f,size.height*0.58f),1.7.dp.toPx(),StrokeCap.Round)
                            drawCircle(badgeColor,1.0.dp.toPx(),Offset(size.width*0.5f,size.height*0.74f))
                        }
                        NoticeKind.INFO -> {
                            listOf(.30f,.54f,.38f).forEachIndexed {i,h->
                                val x=size.width*(.30f+.20f*i)
                                drawLine(badgeColor,Offset(x,size.height*(1-h)/2),Offset(x,size.height*(1+h)/2),1.6.dp.toPx(),StrokeCap.Round)
                            }
                        }
                    }
                }
                Column(Modifier.weight(1f,fill=false)) {
                    Text(shown.text,fontSize=13.sp,lineHeight=17.sp,fontWeight=FontWeight.Medium,color=palette.ink,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    if(shown.detail.isNotEmpty()){
                        Text(shown.detail,fontSize=11.sp,lineHeight=14.sp,color=palette.muted,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
                if(shown.actionLabel.isNotEmpty()){
                    Text(
                        "${shown.actionLabel} ›",
                        fontSize=12.sp,
                        fontWeight=FontWeight.Medium,
                        color=palette.accent,
                        modifier=Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(palette.selected)
                            .padding(horizontal=10.dp,vertical=4.dp)
                    )
                }
            }
        }
    }
}
@Composable internal fun GlyphButton(label: String,glyph: String,click: ()->Unit,enabled: Boolean=true,longClick: (() -> Unit)?=null,longLabel: String="",interactive: Boolean=true,edge: Alignment=Alignment.Center) {
    val interaction=remember {MutableInteractionSource()};val pressed by interaction.collectIsPressedAsState()
    val ink=Ink;val muted=Muted;val accent=Accent
    val highlight=if(LocalPracticePalette.current.dark)Color.White.copy(alpha=.07f) else Color.White.copy(alpha=.75f)
    val scale=animateFloatAsState(if(pressed).97f else 1f,if(LocalReduced.current)snap() else spring(1f,900f),label="control-pressure")
    val content: @Composable () -> Unit={
        Crossfade(glyph,animationSpec=if(LocalReduced.current)snap() else tween(100),label="control-symbol") {symbol ->
        val color=if(enabled||longClick!=null)ink else muted.copy(alpha=.5f)
        Box(Modifier.size(21.dp).graphicsLayer {scaleX=scale.value;scaleY=scale.value}.drawWithCache {
            val strokePx=1.7.dp.toPx();val s=size.width/24f
            val stroke=Stroke(strokePx,cap=StrokeCap.Round,join=StrokeJoin.Round)
            fun makePath(vararg pts: Float,close: Boolean=false)=Path().apply {moveTo(pts[0]*s,pts[1]*s);var i=2;while(i<pts.size){lineTo(pts[i]*s,pts[i+1]*s);i+=2};if(close)close()}
            val cachedPaths=when(symbol){
                "play"->listOf(makePath(9f,5f,20f,12f,9f,19f,close=true) to true)
                "previous"->listOf(makePath(19f,5f,9f,12f,19f,19f,19f,5f) to false)
                "next"->listOf(makePath(5f,5f,15f,12f,5f,19f,5f,5f) to false)
                "back"->if(edge==Alignment.CenterStart)listOf(makePath(9f,6f,3f,12f,9f,18f) to false) else listOf(makePath(14f,6f,8f,12f,14f,18f) to false)
                "all"->listOf(makePath(16f,14f,21f,17f,16f,20f,close=true) to true)
                "refresh"->listOf(makePath(16f,3f,20f,7f,15f,8f) to false)
                "external"->listOf(makePath(9f,5f,5f,5f,5f,19f,19f,19f,19f,15f) to false,makePath(14f,5f,19f,5f,19f,10f) to false)
                else->emptyList()
            }
            onDrawBehind {
                fun line(x1: Float,y1: Float,x2: Float,y2: Float)=drawLine(color,Offset(x1*s,y1*s),Offset(x2*s,y2*s),strokePx,StrokeCap.Round)
                cachedPaths.forEach {(p,fill)->drawPath(p,color,style=if(fill)androidx.compose.ui.graphics.drawscope.Fill else stroke)}
                when(symbol){
                    "pause"->{line(9f,5f,9f,19f);line(16f,5f,16f,19f)}
                    "previous"->line(6f,5f,6f,19f)
                    "next"->line(18f,5f,18f,19f)
                    "close"->{line(7f,7f,17f,17f);line(17f,7f,7f,17f)}
                    "all"->{line(4f,6f,20f,6f);line(4f,11f,14f,11f);line(4f,16f,11f,16f)}
                    "history"->{drawRoundRect(color,Offset(4*s,4*s),androidx.compose.ui.geometry.Size(16*s,16*s),androidx.compose.ui.geometry.CornerRadius(3*s),style=stroke);listOf(8f,12f,16f).forEach {x->listOf(8f,12f,16f).forEach {y->drawCircle(color,1f*s,Offset(x*s,y*s))}}}
                    "refresh"->drawArc(color,35f,280f,false,Offset(4*s,4*s),androidx.compose.ui.geometry.Size(16*s,16*s),style=stroke)
                    "external"->line(19f,5f,11f,13f)
                    "play","back"->Unit
                    else->listOf(5f,12f,19f).forEach {drawCircle(color,1.4f*s,Offset(it*s,12f*s))}
                }
            }
        })
        }
    }
    // Retained fade-out content must not intercept the destination's touches.
    // Keep drawing identical; remove input nodes instead of merely hiding them.
    if(!interactive){
        Box(Modifier.size(48.dp).clearAndSetSemantics {}.drawBehind {
            if(glyph=="play"||glyph=="pause")drawCircle(Brush.verticalGradient(listOf(highlight,accent.copy(alpha=.025f))),radius=20.dp.toPx())
        },contentAlignment=edge){content()}
    }else if(longClick==null&&edge==Alignment.Center){
        IconButton(onClick=click,enabled=enabled,interactionSource=interaction,modifier=Modifier.size(48.dp).drawBehind {
            if(glyph=="play"||glyph=="pause")drawCircle(Brush.verticalGradient(listOf(highlight,accent.copy(alpha=if(pressed).10f else .025f))),radius=20.dp.toPx()*scale.value)
        }.semantics {contentDescription=label}) {content()}
    }else if(longClick==null){
        Box(Modifier.size(48.dp).clickable(interactionSource=interaction,indication=null,enabled=enabled,role=Role.Button,onClick=click)
            .semantics {contentDescription=label},contentAlignment=edge){content()}
    }else{
        val haptic=LocalHapticFeedback.current
        val configuration=androidx.compose.ui.platform.LocalViewConfiguration.current
        val longConfiguration=remember(configuration){object: androidx.compose.ui.platform.ViewConfiguration by configuration {override val longPressTimeoutMillis=450L}}
        val longAction={haptic.performHapticFeedback(HapticFeedbackType.LongPress);longClick()}
        CompositionLocalProvider(androidx.compose.ui.platform.LocalViewConfiguration provides longConfiguration){
            Box(Modifier.size(48.dp).combinedClickable(interactionSource=interaction,indication=null,role=Role.Button,
                onClick={if(enabled)click()},onLongClickLabel=longLabel,onLongClick=longAction,hapticFeedbackEnabled=false)
                .semantics {contentDescription=label;customActions=listOf(CustomAccessibilityAction(longLabel){longAction();true})},contentAlignment=edge){content()}
        }
    }
}

@Composable private fun TransportHeader(model: PracticeModel,interactive: Boolean,home: Boolean,expanded: Boolean,toggleLoop: ()->Unit) {
    val reduced=LocalReduced.current
    val chevron=animateFloatAsState(if(expanded)180f else 0f,if(reduced)snap() else spring(1f,520f),label="loop-chevron")
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(start=18.dp,end=10.dp),verticalAlignment=Alignment.CenterVertically) {
        val openCourse=if(home&&interactive)Modifier.clickable(interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.Button,onClick={model.opened?.course?.let(model::open)}) else Modifier
        Row(Modifier.weight(1f).heightIn(min=48.dp).then(openCourse).then(if(home)Modifier.testTag("home-player-course") else Modifier),verticalAlignment=Alignment.CenterVertically) {
            Crossfade(model.opened?.course?.title.orEmpty(),modifier=Modifier.weight(1f),animationSpec=if(reduced)snap() else tween(180,easing=FastOutSlowInEasing),label="dock-course-title") {title->
                Text(title,fontSize=12.sp,color=Muted,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            if(home)Text("›",fontSize=16.sp,color=Muted,modifier=Modifier.padding(horizontal=6.dp))
        }
        if(model.speed!=1f) {
            Box(Modifier.heightIn(min=48.dp).padding(horizontal=4.dp).testTag("speed-indicator")
                .then(if(interactive)Modifier.clickable(interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.Button,onClick={
                    val next=if(kotlin.math.abs(model.speed-.65f)<.01f).8f else 1f
                    model.updateSpeed(next)
                }) else Modifier)
                .semantics {contentDescription="当前倍速 ${formatSpeed(model.speed)}×"},contentAlignment=Alignment.Center) {
                Text("${formatSpeed(model.speed)}×",fontSize=11.sp,fontWeight=FontWeight.Medium,color=Accent)
            }
        }
        if(!home) {
            Box(Modifier.width(48.dp).heightIn(min=48.dp).testTag("reflex-quick")
                .then(if(interactive)Modifier.toggleable(model.reflex,role=Role.Switch,interactionSource=remember {MutableInteractionSource()},indication=null,onValueChange=model::updateReflex) else Modifier)
                .semantics {contentDescription="反射模式";stateDescription=if(model.reflex)"开启" else "关闭"}) {
                Text("反射",fontSize=11.sp,color=if(model.reflex)Accent else Muted,modifier=Modifier.align(Alignment.Center))
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom=11.dp).size(12.dp,1.dp).background(if(model.reflex)Accent else Color.Transparent))
            }
        }
        if(home||!model.reflex) {
            Box(Modifier.width(48.dp).heightIn(min=48.dp).testTag("translation-quick")
                .then(if(interactive)Modifier.toggleable(model.translation,role=Role.Switch,interactionSource=remember {MutableInteractionSource()},indication=null,onValueChange=model::updateTranslation) else Modifier)
                .semantics {contentDescription="中文翻译";stateDescription=if(model.translation)"开启" else "关闭"}) {
                // Keep label vertically centered with neighboring controls; pin indicator line below.
                Text("中文",fontSize=11.sp,color=if(model.translation)Accent else Muted,modifier=Modifier.align(Alignment.Center))
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom=11.dp).size(12.dp,1.dp).background(if(model.translation)Accent else Color.Transparent))
            }
        }
        Row(Modifier.width(74.dp).heightIn(min=48.dp).testTag("loop-setting")
            .then(if(interactive)Modifier.clickable(interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.Button,onClick=toggleLoop) else Modifier)
            .semantics {contentDescription="循环范围";stateDescription=model.loopMode.label+(if(expanded)"，已展开" else "，已收起")},
            horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically) {
            val label=when(model.loopMode){PracticeLoop.OFF->"不循环";PracticeLoop.ALL_COURSES->"全部";else->model.loopMode.label}
            Text(label,fontSize=11.sp,color=Muted)
            val color=Muted
            Box(Modifier.padding(start=5.dp,end=4.dp).size(8.dp).graphicsLayer {rotationZ=chevron.value}.drawWithCache {
                val stroke=Stroke(1.2.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round)
                val path=Path().apply {moveTo(0f,size.height*.35f);lineTo(size.width*.5f,size.height*.75f);lineTo(size.width,size.height*.35f)}
                onDrawBehind {drawPath(path,color,style=stroke)}
            })
        }
    }
}

@Composable private fun LoopChoices(model: PracticeModel,enabled: Boolean,onChoose: ()->Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom=8.dp).clip(RoundedCornerShape(20.dp)).background(Surface).testTag("loop-choices")) {
        Row(Modifier.fillMaxWidth().selectableGroup().padding(4.dp),verticalAlignment=Alignment.CenterVertically) {
            PracticeLoop.entries.forEach {mode->
                val chosen=model.loopMode==mode
                Box(Modifier.weight(1f).heightIn(min=48.dp).clip(RoundedCornerShape(16.dp)).background(if(chosen)Tint else Color.Transparent)
                    .selectable(chosen,enabled=enabled,interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.RadioButton,onClick={model.updateLoopMode(mode);onChoose()})
                    .testTag("loop-${mode.name}"),contentAlignment=Alignment.Center) {
                    Text(mode.label,fontSize=12.sp,fontWeight=if(chosen)FontWeight.Medium else FontWeight.Normal,color=if(chosen)Accent else Muted)
                }
            }
        }
    }
}
