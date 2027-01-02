package com.rachelsenglish.practice

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.Channel

enum class NoticeKind { INFO, SUCCESS, SYNC, UPDATE, ERROR }
data class NoticeBanner(
    val text: String,
    val detail: String = "",
    val kind: NoticeKind = NoticeKind.INFO,
    val actionLabel: String = "",
    val onAction: (() -> Unit)? = null,
    val durationMs: Long = 2800L
)
data class Playback(val selected: Int=0,val running: Boolean=false,val paused: Boolean=false,
    val progress: Float=0f,val source: Double=-1.0,val repeat: Int=0,val total: Int=0,
    val waitSeconds: Float=0f,val waiting: Boolean=false,val whole: Boolean=true,val taskProgress: Float?=null,
    val prompting: Boolean=false)
data class PlaybackUi(val selected: Int=0,val running: Boolean=false,val paused: Boolean=false,
    val waiting: Boolean=false,val repeat: Int=0,val total: Int=0,val whole: Boolean=true,
    val prompting: Boolean=false)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PracticeModel(application: Application): AndroidViewModel(application) {
    val repository=CourseRepository(application)
    internal var courseOpener: suspend (Course)->OpenLesson=repository::open
    private val prefs=application.getSharedPreferences("practice-native",0)
    var courses by mutableStateOf(repository.courses);private set
    var opened by mutableStateOf<OpenLesson?>(null,referentialEqualityPolicy());private set
    private var readingVisible by mutableStateOf(false)
    val readingLesson: OpenLesson? get()=opened.takeIf {readingVisible}
    var readingSessionId=0L;private set
    var inlineCourseId by mutableStateOf<String?>(null);private set
    var courseChanging by mutableStateOf(false);private set
    private var courseSwitchJob: Job?=null
    private var courseSwitchToken=0
    private var switchingAutomatically=false
    private var playbackCourses by mutableStateOf(emptyList<Course>())
    private val unavailableCourses=mutableSetOf<String>()
    private var unavailableNoticeShown=false
    private var prefetchedCourse: Course?=null
    private var prefetchJob: Deferred<Result<OpenLesson>>?=null
    var loadingId by mutableStateOf<String?>(null);private set
    var syncing by mutableStateOf(false);private set
    var message by mutableStateOf<String?>(null);private set
    var messageIsError by mutableStateOf(false);private set
    var noticeBanner by mutableStateOf<NoticeBanner?>(null);private set
    private val telemetry=PracticeTelemetry(prefs)
    var telemetryEnabled by mutableStateOf(telemetry.enabled);private set
    fun updateTelemetryEnabled(enabled: Boolean){
        telemetry.setEnabled(enabled)
        telemetryEnabled=enabled
    }
    var perfOverlay by mutableStateOf(prefs.getBoolean("perf-overlay",false));private set
    fun updatePerfOverlay(enabled: Boolean){
        perfOverlay=enabled
        prefs.edit().putBoolean("perf-overlay",enabled).apply()
    }
    var dailyGoalMinutes by mutableIntStateOf(
        prefs.getInt("daily-goal-minutes",DEFAULT_DAILY_GOAL_MINUTES).let {if(it in DAILY_GOAL_PRESETS)it else DEFAULT_DAILY_GOAL_MINUTES}
    );private set
    fun updateDailyGoalMinutes(minutes: Int){
        val next=if(minutes in DAILY_GOAL_PRESETS)minutes else minutes.coerceIn(1,120)
        if(next==dailyGoalMinutes)return
        dailyGoalMinutes=next
        prefs.edit().putInt("daily-goal-minutes",next).apply()
        trackFeature("daily_goal_change")
    }
    fun trackFeature(event: String){
        telemetry.recordUsage(event,currentDay.toString())
    }
    fun trackError(kind: String,detail: String){
        telemetry.recordError(kind,detail)
    }
    var drill by mutableStateOf(false);private set
    var repeatCount by mutableIntStateOf(prefs.getInt("repeats",3).coerceIn(2,5));private set
    var reduceTransparency by mutableStateOf(prefs.getBoolean("reduce-transparency",false));private set
    var enhanceContrast by mutableStateOf(prefs.getBoolean("enhance-contrast",false));private set
    var translation by mutableStateOf(prefs.getBoolean("translation",false));private set
    var cues by mutableStateOf(prefs.getBoolean("cues",true));private set
    private val smartCues=SmartCuesTracker()
    var cuesRevision by mutableIntStateOf(0);private set
    fun isSentenceCuesExpanded(sentenceId: Int): Boolean {
        cuesRevision
        return smartCues.shouldExpand(sentenceId,cues,speed)
    }
    fun toggleSentenceCues(sentenceId: Int) {
        val current=smartCues.shouldExpand(sentenceId,cues,speed)
        smartCues.onManualToggle(sentenceId,current)
        cuesRevision++
        if(!current)trackFeature("cues_manual_open")
    }
    var loopMode by mutableStateOf(runCatching {PracticeLoop.valueOf(prefs.getString("loop-mode",null)?:if(prefs.getBoolean("loop",false))"SENTENCE" else "OFF")}.getOrDefault(PracticeLoop.OFF));private set
    val loop: Boolean get()=loopMode==PracticeLoop.SENTENCE
    private val anyLoop: Boolean get()=loopMode!=PracticeLoop.OFF
    var shadow by mutableStateOf(prefs.getBoolean("shadow",false));private set
    var gap by mutableFloatStateOf(prefs.getFloat("gap",1.5f));private set
    var speed by mutableFloatStateOf(prefs.getFloat("speed",1f).let {s->if(s in listOf(.65f,.8f,1f))s else 1f});private set
    var readingMode by mutableStateOf(runCatching {ReadingMode.valueOf(prefs.getString("reading-mode","TEXT")?:"TEXT")}.getOrDefault(ReadingMode.TEXT));private set
    val reflex: Boolean get()=readingMode==ReadingMode.REFLEX
    var lastCourseId by mutableStateOf(prefs.getString("last-course",null));private set
    var lastCoursePosition by mutableIntStateOf(lastCourseId?.let {prefs.getInt("position.$it",0)}?:0);private set
    var seenCourseIds by mutableStateOf((prefs.getStringSet("seen-courses",emptySet())?:emptySet()).toSet());private set
    fun isCourseUnseen(courseId: String,practicedMs: Long): Boolean =
        courseId!=PHRASEBOOK_COURSE_ID&&courseId!=lastCourseId&&practicedMs<=0L&&courseId !in seenCourseIds&&savedPosition(courseId)<=0
    private fun markCourseSeen(courseId: String) {
        if(courseId==PHRASEBOOK_COURSE_ID||courseId in seenCourseIds)return
        val updated=seenCourseIds+courseId
        seenCourseIds=updated
        prefs.edit().putStringSet("seen-courses",updated).apply()
    }
    private var allSavedChunks: List<SavedChunk> = emptyList()
    var savedChunks by mutableStateOf<List<SavedChunk>>(emptyList());private set
    var savedKeySet by mutableStateOf<Set<Pair<String,Int>>>(emptySet());private set
    private var chunksDirty=false
    private var chunkSyncJob: Job?=null
    fun savedPosition(courseId: String): Int = if(courseId==lastCourseId)lastCoursePosition else prefs.getInt("position.$courseId",0)
    fun maxReachedPosition(courseId: String): Int = maxOf(savedPosition(courseId),prefs.getInt("maxpos.$courseId",0))
    private fun recordPosition(courseId: String,pos: Int) {
        val prevMax=prefs.getInt("maxpos.$courseId",0)
        val ed=prefs.edit().putInt("position.$courseId",pos)
        if(pos>prevMax)ed.putInt("maxpos.$courseId",pos)
        ed.apply()
        if(courseId==lastCourseId)lastCoursePosition=pos
    }
    var quizAudioActive by mutableStateOf(false);private set
    fun isSaved(courseId: String,sentenceId: Int): Boolean = (courseId to sentenceId) in savedKeySet
    private fun applySavedChunks(all: List<SavedChunk>) {
        allSavedChunks=all
        val active=all.filter {it.active}
        savedChunks=active
        savedKeySet=active.map {it.courseId to it.sentenceId}.toSet()
    }
    fun toggleSave(courseId: String,sentenceId: Int) {
        if(courseId==PHRASEBOOK_COURSE_ID)return
        val key=courseId to sentenceId
        val existing=allSavedChunks.firstOrNull {it.courseId==courseId&&it.sentenceId==sentenceId}
        val now=maxOf(System.currentTimeMillis(),(existing?.let {maxOf(it.savedAt,it.deletedAt)}?:0L)+1L)
        val updated=if(key in savedKeySet) SavedChunk(courseId,sentenceId,existing?.savedAt?:0L,deletedAt=now)
            else SavedChunk(courseId,sentenceId,savedAt=now,deletedAt=existing?.deletedAt?:0L)
        applySavedChunks(mergeSavedChunks(listOf(updated),allSavedChunks))
        trackFeature("bookmark_toggle")
        chunksDirty=true
        if(!studySyncing&&studySyncStatus!="待同步")studySyncStatus="待同步"
        viewModelScope.launch(Dispatchers.IO){studyStore.writeSavedChunks(listOf(updated))}
        chunkSyncJob?.cancel()
        chunkSyncJob=viewModelScope.launch {delay(1_500);syncStudy()}
    }
    var playbackUi by mutableStateOf(PlaybackUi());private set
    var liveSource by mutableDoubleStateOf(-1.0);private set
    var liveTaskProgress by mutableStateOf<Float?>(null);private set
    var liveWaitSeconds by mutableFloatStateOf(0f);private set
    private var playbackState by mutableStateOf(Playback())
    var mediaChanged: (() -> Unit)?=null
    var playback: Playback
        get()=playbackState
        private set(value){
            val old=playbackState;playbackState=value
            liveSource=value.source;liveTaskProgress=value.taskProgress;liveWaitSeconds=value.waitSeconds
            val nextUi=PlaybackUi(value.selected,value.running,value.paused,value.waiting,value.repeat,value.total,value.whole,value.prompting)
            if(playbackUi!=nextUi)playbackUi=nextUi
            // Position is supplied live; do not rebuild the media session on every UI tick.
            if(old.running!=value.running||old.paused!=value.paused||old.selected!=value.selected||old.waiting!=value.waiting)mediaChanged?.invoke()
        }
    var mediaTaskId by mutableIntStateOf(0);private set
    val hasPlaybackTask: Boolean get()=playback.running||mediaEnded
    var mediaDiscontinuity=0;private set
    var mediaArtwork: ByteArray?=null;private set
    private var artworkJob: Job?=null
    private var mediaTimeline=TaskTimeline(emptyList(),false,false,1f)
    private var mediaOffset=0
    val mediaDurationMs: Long get()=(mediaTimeline.totalSeconds*1000).toLong()
    val mediaEnded: Boolean get()=queue.isNotEmpty()&&index>=queue.size&&!playback.running
    val mediaPositionMs: Long get(){
        val p=playback;val clip=queue.getOrNull(index)
        return if(clip==null)mediaDurationMs else (mediaTimeline.elapsedSeconds(index-mediaOffset,clip.duration*p.progress,
            if(p.waiting)(waitTotal-p.waitSeconds).coerceAtLeast(0f).toDouble() else 0.0)*1000).toLong()
    }
    private val audioHandler=android.os.Handler(android.os.Looper.getMainLooper())
    private var audioStartToken=0
    private fun playAudio(){
        val token=++audioStartToken
        // Let the media service publish its foreground notification before audio focus.
        // A subsequent pause/stop/seek invalidates this pending start.
        audioHandler.post {if(token==audioStartToken&&playback.running&&!playback.paused&&!playback.waiting)player.play()}
    }
    private val waitClock=PlaybackWaitClock()
    private val waitLock=(application.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager)
        .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK,"rachels:practice-gap").apply {setReferenceCounted(false)}
    private fun releaseWaitLock(){if(waitLock.isHeld)waitLock.release()}
    private fun scheduleWait(){
        waitClock.start(android.os.SystemClock.elapsedRealtime(),playback.waitSeconds)
        releaseWaitLock()
        if(playback.waitSeconds>0)waitLock.acquire((playback.waitSeconds*1000).toLong()+5000)
    }
    private fun ensurePlaybackService(){
        getApplication<Application>().startForegroundService(android.content.Intent(getApplication(),PracticePlaybackService::class.java))
    }
    private var quizPlayer: ExoPlayer?=null
    private var quizAudioToken=0
    private var quizOpenJob: Job?=null
    private fun ensureQuizPlayer(): ExoPlayer = quizPlayer ?: ExoPlayer.Builder(getApplication()).build().apply {
        setAudioAttributes(AudioAttributes.DEFAULT,true)
        setHandleAudioBecomingNoisy(true)
        setPlaybackParameters(PlaybackParameters(1f))
        addListener(object: Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if(state==Player.STATE_ENDED||state==Player.STATE_IDLE){quizAudioActive=false}
            }
            override fun onPlayerError(error: PlaybackException) {
                android.util.Log.w("QuizAudio","Quiz audio error: ${error.errorCodeName}",error)
                quizAudioActive=false
                trackError("quiz_audio_error",error.errorCodeName)
            }
        })
        quizPlayer=this
    }
    private val player=ExoPlayer.Builder(application).build().apply {
        setAudioAttributes(AudioAttributes.DEFAULT,true);setHandleAudioBecomingNoisy(true);setWakeMode(androidx.media3.common.C.WAKE_MODE_LOCAL)
        setPlaybackParameters(PlaybackParameters(speed))
    }
    private var continuousActive=false
    internal var audioLoadCount=0;private set
    internal val usesContinuousAudio: Boolean get()=continuousActive
    internal val isAudioPlaying: Boolean get()=player.isPlaying
    private fun makeQueue(lesson: Lesson,start: Int)=if(continuousActive)continuousQueue(lesson,start) else practiceQueue(lesson,start,drill,playAll,repeatCount)
    private var queue=emptyList<Clip>();private var index=0;private var playAll=true;private var openJob: Job?=null;private var openToken=0
    private var taskStart=0
    private var timeline=TaskTimeline(emptyList(),false,false,1f)
    private var waitTotal=0f
    private val listening=ListeningMonitor(application) { removed ->
        if(removed&&opened!=null&&playback.running){pause();notify("耳机已断开 · 播放暂停")}
    }
    private val feedback=ListeningFeedback()
    private var foreground=false
    // Debug/emulator runs must never write synthetic counters into the personal profile.
    private val studyCloud=StudyCloud(if(BuildConfig.DEBUG)"https://study.invalid/" else BuildConfig.CONTENT_BASE_URL)
    private val studyDevice=prefs.getString("study-device",null)?:java.util.UUID.randomUUID().toString().replace("-","").also {prefs.edit().putString("study-device",it).apply()}
    private val studyCacheIdentity="single-study-v1"
    var studySyncing by mutableStateOf(false);private set
    var studySyncStatus by mutableStateOf("待同步");private set
    var studyRevision by mutableIntStateOf(0);private set
    var currentDay by mutableStateOf(java.time.LocalDate.now());private set
    var quizMemory by mutableStateOf(parseQuizMemory(prefs.getString("quiz-memory-v1",null)));private set
    var quizDaily by mutableStateOf(parseQuizDaily(prefs.getString("quiz-daily-v1",null)));private set
    var sentenceListens by mutableStateOf(parseSentenceListens(prefs.getString("sentence-listens-v1",null)));private set
    private var lastRecordedSentenceKey: String? = null
    private var lastRecordedSentenceAtMs: Long = 0L
    private fun recordSentenceListen(courseId: String,groupId: Int){
        if(courseId==PHRASEBOOK_COURSE_ID||quizAudioActive)return
        val key="$courseId:$groupId"
        val now=android.os.SystemClock.elapsedRealtime()
        if(key==lastRecordedSentenceKey&&now-lastRecordedSentenceAtMs<2_500L)return
        lastRecordedSentenceKey=key
        lastRecordedSentenceAtMs=now
        val nextCount=(sentenceListens[key]?:0)+1
        val nextMap=sentenceListens+(key to nextCount)
        sentenceListens=nextMap
        prefs.edit().putString("sentence-listens-v1",serializeSentenceListens(nextMap)).apply()
    }
    // Quiz audio follows system media volume directly; keep unmuted so removing the top-bar toggle never strands users in silence.
    val quizMuted: Boolean = false
    val todayQuizCards: Int get()=quizDaily[currentDay.toString()]?.cards?:0
    val lifetimeQuizCards: Int get()=quizDaily.values.sumOf {it.cards}
    val lifetimeQuizRounds: Int get()=quizDaily.values.sumOf {it.rounds}
    fun quizCardsOn(day: java.time.LocalDate): Int = quizDaily[day.toString()]?.cards?:0
    fun quizDayStatOn(day: java.time.LocalDate): QuizDailyStat = quizDaily[day.toString()]?:QuizDailyStat()
    fun toggleQuizMuted(){}
    fun recordQuizAnswer(exprKey: String,missed: Boolean,responseMs: Long=3_500L,usedHint: Boolean=false){
        refreshCurrentDay()
        val now=System.currentTimeMillis()
        val grade=fsrsImplicitGrade(missed,responseMs,usedHint)
        val updated=fsrsReview(quizMemory[exprKey],grade,now)
        val nextMem=quizMemory+(exprKey to updated)
        quizMemory=nextMem
        val dayKey=currentDay.toString()
        val oldDay=quizDaily[dayKey]?:QuizDailyStat()
        val nextKeys=if(exprKey in oldDay.exprKeys)oldDay.exprKeys else oldDay.exprKeys+exprKey
        val nextMissed=if(missed||usedHint)oldDay.missedKeys+exprKey else oldDay.missedKeys
        val nextCards=if(!missed)oldDay.cards+1 else oldDay.cards
        val nextDaily=quizDaily+(dayKey to oldDay.copy(cards=nextCards,exprKeys=nextKeys,missedKeys=nextMissed))
        quizDaily=nextDaily
        prefs.edit()
            .putString("quiz-memory-v1",serializeQuizMemory(nextMem))
            .putString("quiz-daily-v1",serializeQuizDaily(nextDaily))
            .apply()
        studyRevision++
    }
    private fun boostPassiveSentenceExpressions(course: Course,sentenceId: Int){
        if(course.expressions.isEmpty())return
        val now=System.currentTimeMillis()
        var nextMem=quizMemory
        var changed=false
        course.expressions.forEachIndexed {idx,expr->
            if(expr.group==sentenceId){
                val key="${course.id}:${expr.group}:$idx"
                val boosted=fsrsPassiveBoost(nextMem[key],now)
                if(boosted!=null){
                    nextMem=nextMem+(key to boosted)
                    changed=true
                }
            }
        }
        if(changed){
            quizMemory=nextMem
            prefs.edit().putString("quiz-memory-v1",serializeQuizMemory(nextMem)).apply()
        }
    }
    var appUpdateState by mutableStateOf<AppUpdateState>(AppUpdateState.Idle);private set
    val hasAppUpdate: Boolean get()=appUpdateState is AppUpdateState.Available||appUpdateState is AppUpdateState.ReadyToInstall
    private var appUpdateJob: Job?=null
    fun checkForAppUpdate(explicit: Boolean=true,forceSilent: Boolean=false){
        if(appUpdateState is AppUpdateState.Checking||appUpdateState is AppUpdateState.Downloading)return
        if(explicit)trackFeature("update_check_manual")
        if(!explicit){
            if(BuildConfig.DEBUG)return
            if(!forceSilent){
                val lastCheck=prefs.getLong("app-update-checked-at",0L)
                if(System.currentTimeMillis()-lastCheck<30L*60_000L)return
            }
        }
        appUpdateJob?.cancel()
        if(explicit)appUpdateState=AppUpdateState.Checking
        appUpdateJob=viewModelScope.launch {
            val result=AppUpdater.checkLatest(BuildConfig.VERSION_NAME)
            if(result !is AppUpdateState.Failed){
                prefs.edit().putLong("app-update-checked-at",System.currentTimeMillis()).apply()
            }
            if(explicit||result is AppUpdateState.Available){
                appUpdateState=result
            }
            when(result){
                is AppUpdateState.Available -> showCapsule(
                    text="发现新版本 v${result.release.version}",
                    kind=NoticeKind.UPDATE,
                    actionLabel="更新",
                    onAction={downloadAndInstallAppUpdate()},
                    durationMs=4800L
                )
                is AppUpdateState.UpToDate -> if(explicit)showCapsule(
                    text="已是最新版本",
                    detail="v${BuildConfig.VERSION_NAME}",
                    kind=NoticeKind.SUCCESS,
                    durationMs=2600L
                )
                is AppUpdateState.Failed -> {
                    trackError("update_check_error",result.message)
                    if(explicit)showCapsule(
                        text="检查更新失败",
                        detail="稍后重试",
                        kind=NoticeKind.ERROR,
                        durationMs=3200L
                    )
                }
                else -> {}
            }
        }
    }
    fun downloadAndInstallAppUpdate(){
        val release=(appUpdateState as? AppUpdateState.Available)?.release
            ?:(appUpdateState as? AppUpdateState.ReadyToInstall)?.release
            ?:return
        trackFeature("update_download_start")
        appUpdateJob?.cancel()
        appUpdateState=AppUpdateState.Downloading(release,0L,release.sizeBytes)
        showCapsule("正在下载 v${release.version}",kind=NoticeKind.UPDATE,durationMs=2400L)
        appUpdateJob=viewModelScope.launch {
            val downloaded=AppUpdater.downloadApk(getApplication(),release){done,total->
                appUpdateState=AppUpdateState.Downloading(release,done,total)
            }
            downloaded.onSuccess {file->
                appUpdateState=AppUpdateState.ReadyToInstall(release,file.absolutePath)
                val opened=runCatching {AppUpdater.launchInstall(getApplication(),file)}.getOrDefault(false)
                if(!opened)showCapsule("请允许安装未知应用",detail="返回后再点一次",kind=NoticeKind.UPDATE,durationMs=4500L)
            }.onFailure {err->
                val msg=err.message?:"下载失败，请稍后重试"
                trackError("update_download_error",msg)
                appUpdateState=AppUpdateState.Failed(msg,release.pageUrl)
                showCapsule("安装包下载失败",detail="可点此重试",kind=NoticeKind.ERROR,durationMs=3600L)
            }
        }
    }
    fun installReadyAppUpdate(){
        val ready=appUpdateState as? AppUpdateState.ReadyToInstall?:return
        val file=java.io.File(ready.apkPath)
        if(!file.exists()){
            appUpdateState=AppUpdateState.Available(ready.release)
            downloadAndInstallAppUpdate()
            return
        }
        val opened=runCatching {AppUpdater.launchInstall(getApplication(),file)}.getOrDefault(false)
        if(!opened)notify("请开启「允许安装未知应用」，返回后再点一次即可安装")
    }
    fun recordQuizRoundComplete(){
        refreshCurrentDay()
        val dayKey=currentDay.toString()
        val oldDay=quizDaily[dayKey]?:QuizDailyStat()
        val nextDaily=quizDaily+(dayKey to oldDay.copy(rounds=oldDay.rounds+1))
        quizDaily=nextDaily
        prefs.edit().putString("quiz-daily-v1",serializeQuizDaily(nextDaily)).apply()
        studyRevision++
        syncStudy()
    }
    private fun refreshCurrentDay(){val now=java.time.LocalDate.now();if(now!=currentDay)currentDay=now}
    private var remoteStudy=emptyList<StudyContribution>()
    private var studySyncJob: Job?=null
    fun syncStudy(explicit: Boolean=false){
        refreshCurrentDay()
        if(!studyReady||studySyncing)return
        sampleStudy();flushStudy();val local=studyLedger.snapshot()
        studySyncing=true;studySyncStatus="同步中"
        studySyncJob=viewModelScope.launch {
            try {
                val localChunks=allSavedChunks
                val hadLocalChunks=localChunks.isNotEmpty()
                val (rows,mergedChunks)=withContext(Dispatchers.IO){
                    studyStore.write(local)
                    if(local.isNotEmpty())studyCloud.upload(studyDevice,local)
                    val remote=studyCloud.download().also {studyStore.cacheRemote(studyCacheIdentity,it)}
                    val syncedChunks=runCatching {
                        val uploaded=if(localChunks.isNotEmpty())studyCloud.uploadChunks(localChunks) else true
                        if(!uploaded)null else studyCloud.downloadChunks()?.let {remoteChunks->
                            mergeSavedChunks(localChunks,remoteChunks).also {studyStore.writeSavedChunks(it)}
                        }
                    }.getOrNull()
                    remote to syncedChunks
                }
                remoteStudy=rows
                val chunksOk=mergedChunks!=null
                if(mergedChunks!=null){
                    val nextAll=mergeSavedChunks(allSavedChunks,mergedChunks)
                    val changedDuringSync=allSavedChunks!=localChunks
                    applySavedChunks(nextAll)
                    chunksDirty=changedDuringSync
                }
                studyRevision++
                val allSynced=studyLedger.snapshot()==local&&!chunksDirty&&(chunksOk||!hadLocalChunks)
                studySyncStatus=if(allSynced)"已同步" else "待同步"
                if(!BuildConfig.DEBUG&&telemetryEnabled){
                    val batch=telemetry.snapshot()
                    if(!batch.isEmpty){
                        val uploaded=withContext(Dispatchers.IO){
                            runCatching {studyCloud.uploadTelemetry(studyDevice,BuildConfig.VERSION_NAME,"android",batch)}.getOrDefault(false)
                        }
                        if(uploaded)telemetry.acknowledge(batch)
                    }
                }
                if(explicit){
                    if(!chunksOk&&hadLocalChunks){
                        trackError("chunks_sync_error","saved chunks upload/download unavailable")
                        showCapsule("时长已同步 · 收藏同步暂不可用",kind=NoticeKind.ERROR,durationMs=3400L)
                    } else showCapsule("云端记录已同步",kind=NoticeKind.SYNC,durationMs=2400L)
                }
            }catch(e: kotlinx.coroutines.CancellationException){throw e}
            catch(e: Exception){
                studySyncStatus="待同步"
                trackError("study_sync_error",e.message?:e.javaClass.simpleName)
                if(explicit)showCapsule("暂未同步",detail="记录已保存在本机",kind=NoticeKind.ERROR,durationMs=3200L)
            }
            finally{studySyncing=false}
        }
    }
    private val studyStore=StudyStore(application)
    private var studyLedger=StudyLedger()
    private var studyReady=false
    private val studyWrites=Channel<List<StudyDay>>(Channel.UNLIMITED)
    private val studyMeter=StudyPlaybackMeter()
    private var studySampleAt=android.os.SystemClock.elapsedRealtime()
    private var studySampleWall=System.currentTimeMillis()
    private var studyWaitRemaining: Float?=null
    private var studyDirty=false
    private fun sampleStudy(){
        val now=android.os.SystemClock.elapsedRealtime();val wall=System.currentTimeMillis()
        val elapsed=(now-studySampleAt).coerceAtLeast(0);val previousWall=studySampleWall
        studySampleAt=now;studySampleWall=wall
        val data=opened;val clip=queue.getOrNull(index);val p=playback
        var audio=0L;var follow=0L
        if(studyReady&&data!=null&&clip!=null&&p.running&&!p.paused&&!courseChanging){
            if(p.waiting){
                val remaining=waitClock.remaining(now)
                studyWaitRemaining?.let {before->if(shadow||p.prompting)follow=minOf(elapsed,((before-remaining).coerceAtLeast(0f)*1000).toLong())}
                studyWaitRemaining=remaining;studyMeter.reset()
            }else{
                studyWaitRemaining=null
                if(player.isPlaying||player.playbackState==Player.STATE_ENDED){
                    val measured=if(continuousActive)studyMeter.advance(player.currentPosition,elapsed,0,((data.lesson.continuous?.duration?:0.0)*1000).toLong())
                        else studyMeter.advance(player.currentPosition,elapsed,(clip.lead*1000).toLong(),((clip.duration-.12)*1000).toLong().coerceAtLeast((clip.lead*1000).toLong()))
                    if(volumeBand(listening.environment())!=VolumeBand.MUTED)audio=measured
                }else studyMeter.reset(player.currentPosition)
            }
            if(audio+follow>0){
                val creditCourse=data.lesson.groups.getOrNull(clip.group)?.originCourseId?:data.course.id
                if(creditCourse!=PHRASEBOOK_COURSE_ID){
                    // Anchor to monotonic elapsed time when the wall clock is adjusted.
                    val end=if(kotlin.math.abs(wall-previousWall-elapsed)<=2000)wall else previousWall+elapsed
                    studyLedger.credit(creditCourse,previousWall,end,audio,follow,java.time.ZoneId.systemDefault());studyDirty=true;if(!studySyncing&&studySyncStatus!="待同步")studySyncStatus="待同步"
                }
            }
        }else{studyMeter.reset();studyWaitRemaining=null}
    }
    private fun flushStudy(){if(studyReady&&studyDirty){studyDirty=false;studyWrites.trySend(studyLedger.takeChanges())}}
    fun studySnapshot(): List<StudyDay>{sampleStudy();flushStudy();return mergeStudy(studyDevice,studyLedger.snapshot(),remoteStudy)}

    init {
        if(!BuildConfig.DEBUG){
            telemetry.installUncaughtHandler()
            trackFeature("app_open")
            val prevVersion=prefs.getString("last-launched-version",null)
            if(prevVersion!=null&&prevVersion!=BuildConfig.VERSION_NAME&&isNewerSemanticVersion(BuildConfig.VERSION_NAME,prevVersion)){
                showCapsule("已更新至 v${BuildConfig.VERSION_NAME}",kind=NoticeKind.SUCCESS,durationMs=3600L)
            }
            if(prevVersion!=BuildConfig.VERSION_NAME){
                prefs.edit().putString("last-launched-version",BuildConfig.VERSION_NAME).apply()
            }
        }
        viewModelScope.launch {
            val loadedSaved=withContext(Dispatchers.IO){
                check(prefs.edit().putString("study-device",studyDevice).remove("study-session").remove("study-account").remove("study-session-expires").commit())
                studyLedger=StudyLedger(studyStore.read())
                remoteStudy=studyStore.readRemote(studyCacheIdentity)
                studyStore.readAllSavedChunks()
            }
            applySavedChunks(loadedSaved)
            studyReady=true;studyRevision++;syncStudy()
            for(rows in studyWrites)withContext(Dispatchers.IO){studyStore.write(rows)}
        }
        viewModelScope.launch {while(true){delay(60_000);syncStudy()}}
        viewModelScope.launch {var ticks=0;while(true){delay(500);sampleStudy();if(++ticks%20==0)flushStudy()}}
        player.addListener(object: Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {if(state==Player.STATE_ENDED&&playback.running&&!playback.waiting){if(continuousActive)finishContinuous() else enterWait()}}
            override fun onPlayerError(error: PlaybackException) {
                android.util.Log.w("CoursePlayback","Audio error: ${error.errorCodeName}",error)
                trackError("audio_playback_error","${opened?.course?.id.orEmpty()}: ${error.errorCodeName}")
                if(loopMode==PracticeLoop.ALL_COURSES){opened?.course?.id?.let {unavailableCourses.add(it)};changeCourse(1,true)}
                else {stop();notify("音频播放失败，请重新打开课程。",true)}
            }
            override fun onPlayWhenReadyChanged(ready: Boolean,reason: Int) {
                if(!ready&&(reason==Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS||reason==Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)&&playback.running)pause()
            }
        })
        viewModelScope.launch {
            while(true){delay(if(foreground)32 else 100);val now=android.os.SystemClock.elapsedRealtime()
                val state=playback
                if(state.running&&!state.paused&&!courseChanging){
                    if(state.waiting){
                        val left=waitClock.remaining(now)
                        if(left<=0){
                            if(state.prompting){
                                releaseWaitLock();studyWaitRemaining=null
                                playback=state.copy(waiting=false,prompting=false,waitSeconds=0f,taskProgress=taskProgress(0f))
                                playAudio()
                            } else advance()
                        } else playback=state.copy(waitSeconds=left,taskProgress=if(state.prompting)taskProgress(0f) else taskProgress(1f,left))
                    }
                    else if(player.isPlaying&&continuousActive)updateContinuousPosition(player.currentPosition)
                    else if(player.isPlaying){queue.getOrNull(index)?.let { clip ->
                        val elapsed=player.currentPosition/1000.0
                        playback=state.copy(progress=(elapsed/clip.duration).toFloat().coerceIn(0f,1f),source=clip.sourceStart+elapsed-clip.lead,taskProgress=taskProgress((elapsed/clip.duration).toFloat()))
                    }}
                }
            }
        }
        sync(false)
        viewModelScope.launch {while(true){delay(800);if(foreground&&opened!=null&&playback.running&&!playback.paused)checkListening()}}
    }
    fun foreground(value: Boolean){foreground=value;if(value){refreshCurrentDay();checkForAppUpdate(explicit=false)} else {sampleStudy();flushStudy()};syncStudy()}
    private fun checkListening(){
        if(quizAudioActive)return
        feedback.update(listening.environment(),android.os.SystemClock.elapsedRealtime())?.let {notify(it)}
    }
    fun showCapsule(
        text: String,
        detail: String="",
        kind: NoticeKind=NoticeKind.INFO,
        actionLabel: String="",
        onAction: (() -> Unit)?=null,
        durationMs: Long=2800L
    ){
        if(noticeBanner?.kind==NoticeKind.UPDATE&&kind!=NoticeKind.UPDATE&&kind!=NoticeKind.ERROR)return
        messageIsError=kind==NoticeKind.ERROR
        message=text
        noticeBanner=NoticeBanner(text,detail,kind,actionLabel,onAction,durationMs)
    }
    fun notify(text: String,error: Boolean=false){
        val kind=if(error)NoticeKind.ERROR else NoticeKind.INFO
        showCapsule(text,kind=kind,durationMs=if(error)4200L else 2800L)
    }
    fun consumeMessage(){message=null;noticeBanner=null}
    fun sync(explicit: Boolean=true,quietSuccess: Boolean=false){if(syncing)return;syncing=true;viewModelScope.launch {
        try {
            val previous=courses;val next=repository.sync();courses=next;prepareNextCourse()
            if(explicit&&!quietSuccess)showCapsule(if(next==previous)"已是最新" else "已更新课程",kind=NoticeKind.SUCCESS,durationMs=2400L)
            if(explicit)checkForAppUpdate(explicit=false,forceSilent=true)
        }catch(e: Exception){
            trackError("course_sync_error",e.message?:e.javaClass.simpleName)
            if(explicit)showCapsule("课程同步失败",detail="已缓存课程仍可用",kind=NoticeKind.ERROR,durationMs=3400L)
        }finally{syncing=false}
    }}
    private fun cancelCourseSwitch(){courseSwitchToken++;courseSwitchJob?.cancel();courseSwitchJob=null;courseChanging=false;switchingAutomatically=false}
    private fun cancelPrefetch(){prefetchJob?.cancel();prefetchJob=null;prefetchedCourse=null}
    private fun setArtwork(result: OpenLesson){
        artworkJob?.cancel();mediaArtwork=null
        artworkJob=viewModelScope.launch {
            val bytes=repository.mediaArtwork(result.course)
            if(opened===result){mediaArtwork=bytes;mediaChanged?.invoke()}
        }
    }
    fun openAtSentence(course: Course,sentenceId: Int,autoPlay: Boolean=true){
        stopQuizAudio()
        if(course.id!=PHRASEBOOK_COURSE_ID){
            recordPosition(course.id,sentenceId.coerceAtLeast(0))
        }
        val current=opened
        if(current!=null&&current.course.id==course.id&&!courseChanging){
            val target=sentenceId.coerceIn(current.lesson.groups.indices)
            openToken++;openJob?.cancel();loadingId=null;readingVisible=true;readingSessionId++;inlineCourseId=null
            smartCues.reset(target);cuesRevision++
            start(selected=target,all=true,playWhenReady=autoPlay)
            return
        }
        open(course,autoPlay=autoPlay)
    }
    fun open(course: Course,autoPlay: Boolean=false){
        stopQuizAudio()
        trackFeature("course_open")
        if(course.id==PHRASEBOOK_COURSE_ID){openPhrasebook();return}
        if(opened?.course?.id==course.id&&!readingVisible&&hasPlaybackTask&&!courseChanging){
            openToken++;openJob?.cancel();loadingId=null;readingVisible=true;readingSessionId++;inlineCourseId=null
            if(autoPlay&&(!playback.running||playback.paused))toggle()
            return
        }
        val wasChanging=courseChanging;cancelCourseSwitch();if(wasChanging)stopPlayback()
        val token=++openToken;openJob?.cancel();loadingId=course.id;openJob=viewModelScope.launch {
        try {val result=courseOpener(course);if(token!=openToken)return@launch
            stopPlayback();queue=emptyList();index=0;refreshTimeline();opened=result;readingVisible=true;readingSessionId++;inlineCourseId=null;if(loopMode!=PracticeLoop.ALL_COURSES)drill=false
            lastCourseId=course.id;prefs.edit().putString("last-course",course.id).apply()
            markCourseSeen(course.id)
            val restoredPos=prefs.getInt("position.${course.id}",0).coerceIn(result.lesson.groups.indices)
            lastCoursePosition=restoredPos
            smartCues.reset(restoredPos);cuesRevision++
            setArtwork(result)
            playback=Playback(selected=restoredPos)
            if(autoPlay)start(restoredPos,playWhenReady=true)
            if(result.offlineFallback)notify("已打开本地课程")
        }catch(e: kotlinx.coroutines.CancellationException){throw e}catch(e: Exception){trackError("course_open_error","${course.id}: ${e.message?:e.javaClass.simpleName}");notify("课程下载失败，请稍后重试。",true)}finally{if(token==openToken)loadingId=null}
    }}
    fun playCourseSentence(course: Course, sentenceId: Int) {
        stopQuizAudio()
        playSingleSentenceInternal(course,sentenceId)
    }
    /**
     * Plays a single quiz sentence once at fixed 1.0x native speed on a physically isolated ExoPlayer.
     * Immune to course loop/drill/shadow/reflex modes and never overwrites the user's opened course.
     */
    fun playQuizSentence(course: Course, sentenceId: Int) {
        val token=++quizAudioToken
        quizOpenJob?.cancel()
        quizOpenJob=null
        quizPlayer?.let { p -> p.stop(); p.clearMediaItems() }
        if(playback.running&&!playback.paused)pause()
        quizAudioActive=true
        quizOpenJob=viewModelScope.launch {
            try {
                val result=if(opened?.course?.id==course.id) opened!! else courseOpener(course)
                if(token!=quizAudioToken)return@launch
                val target=sentenceId.coerceIn(result.lesson.groups.indices)
                val group=result.lesson.groups[target]
                val uri=repository.audio(result,group.audioFile)
                if(token!=quizAudioToken)return@launch
                val qp=ensureQuizPlayer()
                qp.stop()
                qp.clearMediaItems()
                qp.setMediaItem(MediaItem.fromUri(uri))
                qp.setPlaybackParameters(PlaybackParameters(1f))
                qp.prepare()
                qp.play()
            }catch(e: kotlinx.coroutines.CancellationException){throw e}
            catch(e: Exception){
                if(token==quizAudioToken){
                    quizAudioActive=false
                    trackError("quiz_audio_error","${course.id}: ${e.message?:e.javaClass.simpleName}")
                    notify("原声加载失败，请稍后重试。",true)
                }
            }finally{
                if(token==quizAudioToken)quizOpenJob=null
            }
        }
    }
    fun stopQuizAudio() {
        quizAudioToken++
        quizOpenJob?.cancel()
        quizOpenJob=null
        quizPlayer?.let { p -> p.stop(); p.clearMediaItems() }
        quizAudioActive=false
    }
    private fun playSingleSentenceInternal(course: Course, sentenceId: Int) {
        val current=opened
        if(current!=null&&current.course.id==course.id&&!courseChanging) {
            val target=sentenceId.coerceIn(current.lesson.groups.indices)
            start(selected=target,all=false,playWhenReady=true)
            return
        }
        val wasChanging=courseChanging;cancelCourseSwitch();if(wasChanging)stopPlayback()
        val token=++openToken;openJob?.cancel();loadingId=course.id;openJob=viewModelScope.launch {
            try {
                val result=courseOpener(course);if(token!=openToken)return@launch
                stopPlayback();queue=emptyList();index=0;refreshTimeline();opened=result;inlineCourseId=null;if(loopMode!=PracticeLoop.ALL_COURSES)drill=false
                setArtwork(result)
                val target=sentenceId.coerceIn(result.lesson.groups.indices)
                smartCues.reset(target);cuesRevision++
                playback=Playback(selected=target)
                start(selected=target,all=false,playWhenReady=true)
            }catch(e: kotlinx.coroutines.CancellationException){throw e}
            catch(e: Exception){
                trackError(if(quizAudioActive)"quiz_audio_error" else "course_audio_error","${course.id}: ${e.message?:e.javaClass.simpleName}")
                notify("课程音频加载失败，请稍后重试。",true)
            }
            finally{if(token==openToken)loadingId=null}
        }
    }
    fun openPhrasebook(){
        stopQuizAudio()
        trackFeature("phrasebook_open")
        val snapshot=savedChunks
        if(snapshot.isEmpty()){notify("在课程中点书签，即可收藏常听句子");return}
        if(opened?.course?.id==PHRASEBOOK_COURSE_ID&&!readingVisible&&hasPlaybackTask&&!courseChanging){
            openToken++;openJob?.cancel();loadingId=null;readingVisible=true;readingSessionId++;inlineCourseId=null;return
        }
        val wasChanging=courseChanging;cancelCourseSwitch();if(wasChanging)stopPlayback()
        val token=++openToken;openJob?.cancel();loadingId=PHRASEBOOK_COURSE_ID;openJob=viewModelScope.launch {
            try {
                val courseById=courses.associateBy {it.id}
                val loaded=mutableMapOf<String,OpenLesson>()
                for(courseId in snapshot.map {it.courseId}.distinct()){
                    val c=courseById[courseId]?:continue
                    runCatching {courseOpener(c)}.getOrNull()?.let {loaded[courseId]=it}
                }
                if(token!=openToken)return@launch
                val virtual=buildPhrasebookLesson(snapshot,loaded,repository::audio)
                if(virtual==null){notify("暂无可播放的收藏语块",true);return@launch}
                stopPlayback();queue=emptyList();index=0;refreshTimeline();opened=virtual;readingVisible=true;readingSessionId++;inlineCourseId=null;if(loopMode!=PracticeLoop.ALL_COURSES)drill=false
                smartCues.reset(0);cuesRevision++
                setArtwork(virtual)
                playback=Playback(selected=0)
            }catch(e: kotlinx.coroutines.CancellationException){throw e}
            catch(e: Exception){notify("加载直觉句库失败，请稍后重试。",true)}
            finally{if(token==openToken)loadingId=null}
        }
    }
    fun back(){openToken++;openJob?.cancel();loadingId=null;stop();readingVisible=false;readingSessionId++;inlineCourseId=null;opened=null;artworkJob?.cancel();mediaArtwork=null;mediaChanged?.invoke()}
    private fun hideReading(){readingVisible=false;readingSessionId++;inlineCourseId=null}
    fun leaveReading(){
        if(opened!=null&&(hasPlaybackTask||loopMode==PracticeLoop.ALL_COURSES)){openToken++;openJob?.cancel();loadingId=null;hideReading()}
        else back()
    }
    fun finishBack(origin: OpenLesson?){if(opened===origin){
        if(hasPlaybackTask||loopMode==PracticeLoop.ALL_COURSES)hideReading()
        else {
            // Do not cancel a new manual open which is still downloading while
            // this visual return settles onto the library.
            stop();readingVisible=false;readingSessionId++;inlineCourseId=null;opened=null
            artworkJob?.cancel();mediaArtwork=null;mediaChanged?.invoke()
        }
    }}
    fun finishReadingBack(session: Long){if(session==readingSessionId)finishBack(opened)}
    private fun navigationCourses(): List<Course> =if(loopMode==PracticeLoop.ALL_COURSES&&playbackCourses.isNotEmpty())playbackCourses else courses
    fun canChangeCourse(direction: Int): Boolean {
        val id=opened?.course?.id?:return false
        if(id==PHRASEBOOK_COURSE_ID)return false
        val entries=navigationCourses();val at=entries.indexOfFirst {it.id==id}
        return at>=0&&(if(loopMode==PracticeLoop.ALL_COURSES)entries.isNotEmpty() else if(direction>0)at<entries.lastIndex else at>0)
    }
    private fun capturePlaybackCourses(){playbackCourses=courses.toList();unavailableCourses.clear();unavailableNoticeShown=false;cancelPrefetch()}
    private fun prepareNextCourse(){
        if(loopMode!=PracticeLoop.ALL_COURSES||opened==null)return
        val entries=navigationCourses();val id=courseNavigationOrder(entries.map {it.id},opened!!.course.id,1,true).firstOrNull {it !in unavailableCourses}?:return
        val next=courses.firstOrNull {it.id==id}?:entries.first {it.id==id}
        if(prefetchedCourse==next&&prefetchJob!=null)return
        cancelPrefetch();prefetchedCourse=next
        prefetchJob=viewModelScope.async {
            try {val result=courseOpener(next);repository.cover(next);Result.success(result)}
            catch(e: kotlinx.coroutines.CancellationException){throw e}
            catch(e: Exception){Result.failure(e)}
        }
    }
    fun changeCourse(direction: Int,automatic: Boolean=false){
        val origin=opened?:return
        if(automatic&&courseChanging)return
        if(!automatic){if(unavailableCourses.isNotEmpty())cancelPrefetch();unavailableCourses.clear();unavailableNoticeShown=false}
        if(loopMode==PracticeLoop.ALL_COURSES&&playbackCourses.none {it.id==origin.course.id})capturePlaybackCourses()
        val entries=navigationCourses().toList()
        val latest=courses.associateBy {it.id};val captured=entries.associateBy {it.id}
        val candidates=courseNavigationOrder(entries.map {it.id},origin.course.id,direction,loopMode==PracticeLoop.ALL_COURSES)
            .filter {it !in unavailableCourses}.map {id->latest[id]?:captured.getValue(id)}
        if(candidates.isEmpty()){
            if(automatic){stop();notify("暂无可播放课程，请检查网络后重试。",true)}
            return
        }
        cancelCourseSwitch();openToken++;openJob?.cancel();loadingId=null
        sampleStudy();audioStartToken++
        if(playback.waiting)playback=playback.copy(waitSeconds=waitClock.remaining(android.os.SystemClock.elapsedRealtime()))
        releaseWaitLock();player.pause()
        val token=++courseSwitchToken;courseChanging=true;switchingAutomatically=automatic;mediaChanged?.invoke()
        if(playback.running&&!playback.paused)waitLock.acquire(120_000)
        courseSwitchJob=viewModelScope.launch {
            var skipped=unavailableCourses.isNotEmpty()
            try {
                // One minute for the complete traversal, rather than a fresh
                // network timeout for every course in a large offline library.
                val result=withTimeout(60_000){
                    var available: OpenLesson?=null
                    for(course in candidates){
                        available=try {
                            if(prefetchedCourse==course&&prefetchJob!=null)prefetchJob!!.await().getOrThrow() else courseOpener(course)
                        }catch(e: kotlinx.coroutines.CancellationException){throw e}
                        catch(e: Exception){android.util.Log.w("CoursePlayback","Course unavailable: ${course.id}",e);unavailableCourses.add(course.id);skipped=true;continue}
                        break
                    }
                    available
                }
                if(token!=courseSwitchToken)return@launch
                if(result==null){stopPlayback();notify("暂时无法切换课程，请检查网络后重试。",true);return@launch}
                val play=playback.running&&!playback.paused
                stopPlayback();queue=emptyList();index=0;opened=result;inlineCourseId=if(readingVisible)result.course.id else null
                smartCues.reset(0);cuesRevision++
                setArtwork(result);playback=Playback();courseChanging=false;switchingAutomatically=false
                start(0,playWhenReady=play,resetFailures=false,manual=false)
                if(skipped&&!unavailableNoticeShown){unavailableNoticeShown=true;notify("部分课程暂不可用，已跳过")}
            }catch(e: TimeoutCancellationException){
                if(token==courseSwitchToken){stopPlayback();cancelPrefetch();notify("暂时无法切换课程，请检查网络后重试。",true)}
            }finally{if(token==courseSwitchToken){releaseWaitLock();courseChanging=false;switchingAutomatically=false;courseSwitchJob=null}}
        }
    }

    fun updateDrill(value: Boolean){if(drill==value)return;val resume=playback.running;val paused=playback.paused;stopPlayback();drill=value;mediaChanged?.invoke();playback=playback.copy(progress=0f);if(resume)start(playWhenReady=!paused,manual=false)}
    fun updateRepeatCount(value: Int){
        val count=value.coerceIn(2,5);if(count==repeatCount)return
        sampleStudy();repeatCount=count;prefs.edit().putInt("repeats",count).apply()
        if(!drill||!playback.running)return
        val data=opened?:return;val current=queue.getOrNull(index)?:return
        val updated=practiceQueue(data.lesson,taskStart,true,playAll,count)
        val nextIndex=updated.indexOfFirst {it.file==current.file&&it.whole==current.whole&&it.repeat==current.repeat.coerceAtMost(count)}
        if(nextIndex>=0){queue=updated;index=nextIndex;playback=playback.copy(repeat=current.repeat.coerceAtMost(count),total=count);refreshTimeline()}
    }
    fun updateReduceTransparency(v: Boolean){reduceTransparency=v;prefs.edit().putBoolean("reduce-transparency",v).apply()}
    fun updateEnhanceContrast(v: Boolean){enhanceContrast=v;prefs.edit().putBoolean("enhance-contrast",v).apply()}
    fun updateTranslation(v: Boolean){translation=v;prefs.edit().putBoolean("translation",v).apply()}
    fun updateCues(v: Boolean){cues=v;prefs.edit().putBoolean("cues",v).apply()}
    fun updateLoop(v: Boolean)=updateLoopMode(if(v)PracticeLoop.SENTENCE else PracticeLoop.OFF)
    fun updateLoopMode(mode: PracticeLoop){
        if(mode==loopMode)return
        val wasContinuous=continuousActive
        val source=currentSource();val paused=playback.paused
        sampleStudy()
        if(mode!=PracticeLoop.ALL_COURSES){cancelPrefetch();if(switchingAutomatically)stop()}
        else capturePlaybackCourses()
        loopMode=mode;prefs.edit().putString("loop-mode",mode.name).apply()
        val shouldContinuous=canUseContinuous()
        if(playback.running&&wasContinuous!=shouldContinuous){restartAtSource(source,paused);return}
        if(mode==PracticeLoop.LESSON&&playAll&&opened!=null&&queue.isNotEmpty()){
            val current=queue.getOrNull(index);val ended=index>=queue.size
            val updated=makeQueue(opened!!.lesson,0)
            index=if(ended)updated.size else updated.indexOfFirst {it.group==current?.group&&it.repeat==current?.repeat&&it.file==current?.file}.coerceAtLeast(0)
            queue=updated;taskStart=0
        }
        refreshTimeline();prepareNextCourse()
    }
    private fun canUseContinuous()=!drill&&!shadow&&playAll&&loopMode!=PracticeLoop.SENTENCE&&readingMode!=ReadingMode.REFLEX&&opened?.lesson?.continuous!=null
    private fun currentSource(): Double {
        if(continuousActive)return (opened?.lesson?.continuous?.sourceStart?:0.0)+player.currentPosition/1000.0
        val clip=queue.getOrNull(index)?:return playback.source
        return clip.sourceStart+player.currentPosition/1000.0-clip.lead
    }
    private fun restartAtSource(source: Double,paused: Boolean){
        val selected=playback.selected;val all=playAll
        start(selected,all,playWhenReady=!paused,manual=false)
        val clip=queue.getOrNull(index)?:return
        if(continuousActive){
            val offset=((source-opened!!.lesson.continuous!!.sourceStart)*1000).toLong().coerceAtLeast(0)
            player.seekTo(offset);studyMeter.reset(offset);updateContinuousPosition(offset)
        }else{
            val offset=((source-clip.sourceStart+clip.lead)*1000).toLong().coerceIn(0,(clip.duration*1000).toLong())
            player.seekTo(offset);studyMeter.reset(offset)
            playback=playback.copy(progress=(offset/1000.0/clip.duration).toFloat(),source=source)
        }
        if(paused)pause()
    }
    fun updateShadow(v: Boolean){
        if(shadow==v)return
        trackFeature("shadow_toggle")
        val source=currentSource();val paused=playback.paused
        sampleStudy();shadow=v;prefs.edit().putBoolean("shadow",v).apply()
        if(playback.running&&continuousActive!=canUseContinuous())restartAtSource(source,paused) else refreshTimeline()
    }
    fun updateGap(v: Float){sampleStudy();gap=v;prefs.edit().putFloat("gap",v).apply();refreshTimeline()}
    fun updateSpeed(v: Float){
        val next=if(v in listOf(.65f,.8f,1f))v else v.coerceIn(.65f,1f)
        if(speed==next)return
        trackFeature("speed_${(next*100f).toInt()}")
        sampleStudy();speed=next;prefs.edit().putFloat("speed",next).apply()
        player.setPlaybackParameters(PlaybackParameters(next))
        refreshTimeline()
    }
    fun updateReflex(enabled: Boolean)=updateReadingMode(if(enabled)ReadingMode.REFLEX else ReadingMode.TEXT)
    fun updateReadingMode(mode: ReadingMode){
        if(readingMode==mode)return
        trackFeature("reflex_${mode.name.lowercase()}")
        val source=currentSource();val paused=playback.paused
        readingMode=mode;prefs.edit().putString("reading-mode",mode.name).apply()
        if(playback.running&&continuousActive!=canUseContinuous())restartAtSource(source,paused)
    }
    fun start(selected: Int=playback.selected,all: Boolean=true,playWhenReady: Boolean=true,resetFailures: Boolean=true,manual: Boolean=true){
        if(playWhenReady)stopQuizAudio()
        val data=opened?:return
        if(manual&&playWhenReady){smartCues.onManualStart(selected,android.os.SystemClock.elapsedRealtime());cuesRevision++}
        if(resetFailures){cancelCourseSwitch();unavailableCourses.clear();unavailableNoticeShown=false}
        if(loopMode==PracticeLoop.ALL_COURSES&&playbackCourses.none {it.id==data.course.id})capturePlaybackCourses()
        stopPlayback();mediaTaskId++;playAll=all;taskStart=if(loopMode==PracticeLoop.LESSON&&all)0 else selected
        continuousActive=canUseContinuous();queue=makeQueue(data.lesson,taskStart);index=queue.indexOfFirst {it.group==selected}.coerceAtLeast(0);refreshTimeline()
        if(queue.isNotEmpty()){if(playWhenReady){ensurePlaybackService();checkListening()};begin(!playWhenReady);prepareNextCourse()}
    }
    fun previous(){start((playback.selected-1).coerceAtLeast(0),playWhenReady=!playback.running||!playback.paused)}
    fun next(){val last=opened?.lesson?.groups?.lastIndex?:return;start((playback.selected+1).coerceAtMost(last),playWhenReady=!playback.running||!playback.paused)}
    fun toggle(){stopQuizAudio();if(courseChanging){val playing=playback.running&&!playback.paused;playback=playback.copy(running=true,paused=playing);if(playing)releaseWaitLock() else {ensurePlaybackService();if(!waitLock.isHeld)waitLock.acquire(120_000)};return};when{!playback.running->start();playback.paused->{sampleStudy();studyMeter.reset(player.currentPosition);studyWaitRemaining=playback.waitSeconds;checkListening();ensurePlaybackService();playback=playback.copy(paused=false);if(playback.waiting)scheduleWait() else playAudio()};else->pause()}}
    fun pause(){sampleStudy();flushStudy();syncStudy();audioStartToken++;if(playback.running&&!playback.paused){
        val remaining=if(playback.waiting&&!courseChanging)waitClock.remaining(android.os.SystemClock.elapsedRealtime()) else playback.waitSeconds
        playback=playback.copy(paused=true,waitSeconds=remaining);releaseWaitLock();player.pause()
    }}
    fun stop(){cancelCourseSwitch();cancelPrefetch();stopPlayback()}
    private fun stopPlayback(){
        if(BuildConfig.DEBUG&&loopMode==PracticeLoop.ALL_COURSES&&playback.running)android.util.Log.w("CoursePlayback","Logical task stop: ${opened?.course?.id} selected=${playback.selected} changing=$courseChanging",Throwable("Stop caller"))
        sampleStudy();flushStudy();syncStudy();studyMeter.reset();studyWaitRemaining=null;audioStartToken++;releaseWaitLock();playback=playback.copy(running=false,paused=false,waiting=false,prompting=false,source=-1.0,repeat=0,taskProgress=null);player.stop()}
    fun seekMedia(positionMs: Long){
        if(queue.isEmpty()||opened==null||mediaTimeline.clipCount==0)return
        sampleStudy();studyMeter.reset();studyWaitRemaining=null
        if(continuousActive){seekContinuous(positionMs);return}
        val paused=!playback.running||playback.paused
        // The system exposes integer milliseconds; its displayed endpoint can
        // round down from the precise audio timeline by less than one millisecond.
        val point=if(positionMs>=mediaDurationMs)TaskPoint(mediaTimeline.clipCount,0.0,0.0,false)
            else mediaTimeline.locate(positionMs.coerceAtLeast(0)/1000.0)
        if(point.index>=mediaTimeline.clipCount){
            if(loopMode==PracticeLoop.ALL_COURSES){changeCourse(1,true);return}
            if(anyLoop){seekMedia(0);return}
            index=queue.size;stop();playback=playback.copy(selected=queue.last().group,progress=1f,taskProgress=if(timeline.spansSentences)1f else null);mediaChanged?.invoke();return
        }
        audioStartToken++;releaseWaitLock();player.pause()
        index=mediaOffset+point.index
        begin(paused)
        val clip=queue[index]
        player.seekTo((point.clipSeconds*1000).toLong())
        studyMeter.reset((point.clipSeconds*1000).toLong())
        waitTotal=clipWaitSeconds(queue,index,drill,shadow,gap,anyLoop,speed).toFloat()
        playback=playback.copy(progress=(point.clipSeconds/clip.duration).toFloat(),waiting=point.waiting,prompting=false,
            waitSeconds=(waitTotal-point.waitSeconds).toFloat().coerceAtLeast(0f),
            source=if(point.waiting)-1.0 else clip.sourceStart+point.clipSeconds-clip.lead,
            taskProgress=taskProgress((point.clipSeconds/clip.duration).toFloat(),if(point.waiting)(waitTotal-point.waitSeconds).toFloat() else null))
        studyWaitRemaining=if(point.waiting)playback.waitSeconds else null
        if(point.waiting)waitClock.start(android.os.SystemClock.elapsedRealtime(),playback.waitSeconds)
        if(paused)pause() else if(point.waiting){player.pause();scheduleWait()}
        mediaChanged?.invoke()
    }
    private fun begin(paused: Boolean=false){studyMeter.reset(0);studyWaitRemaining=null;releaseWaitLock();val data=opened?:return;val clip=queue.getOrNull(index)?:return
        if(paused)player.pause()
        val shouldPrompt=!paused&&readingMode==ReadingMode.REFLEX&&!continuousActive&&clip.repeat==1&&(index==0||queue.getOrNull(index-1)?.group!=clip.group)
        val promptSec=if(shouldPrompt)reflexPromptSeconds(clip,speed) else 0f
        if(shouldPrompt){waitTotal=promptSec;studyWaitRemaining=promptSec}
        playback=Playback(clip.group,true,paused,0f,-1.0,if(drill)clip.repeat else 0,clip.total,waitSeconds=promptSec,waiting=shouldPrompt,whole=clip.whole,taskProgress=taskProgress(0f),prompting=shouldPrompt)
        if(data.course.id!=PHRASEBOOK_COURSE_ID&&!quizAudioActive){
            recordPosition(data.course.id,clip.group)
            if(!paused)recordSentenceListen(data.course.id,clip.group)
            boostPassiveSentenceExpressions(data.course,clip.group)
        }
        if(continuousActive){
            val audio=data.lesson.continuous!!;val position=((clip.sourceStart-audio.sourceStart)*1000).toLong()
            val id="continuous-${data.course.id}-${data.course.version}"
            if(player.currentMediaItem?.mediaId==id&&player.playbackState!=Player.STATE_IDLE)player.seekTo(position)
            else {audioLoadCount++;player.setMediaItem(MediaItem.Builder().setMediaId(id).setUri(repository.audio(data,audio.audioFile)).build(),position);player.prepare()}
            studyMeter.reset(position);updateContinuousPosition(position)
        }else {audioLoadCount++;player.setMediaItem(MediaItem.fromUri(repository.audio(data,clip.file)));player.prepare()}
        if(paused)player.pause() else if(shouldPrompt)scheduleWait() else playAudio()
    }
    private fun updateContinuousPosition(positionMs: Long){
        val audio=opened?.lesson?.continuous?:return
        val source=audio.sourceStart+positionMs/1000.0
        index=continuousClipIndex(queue,source)
        val clip=queue.getOrNull(index)?:return
        val progress=((source-clip.sourceStart)/clip.duration).toFloat().coerceIn(0f,1f)
        if(playback.selected!=clip.group){
            val prev=playback.selected
            smartCues.onAutoAdvance(prev,clip.group,loopMode,drill,android.os.SystemClock.elapsedRealtime());cuesRevision++
            val cid=opened!!.course.id
            if(cid!=PHRASEBOOK_COURSE_ID&&!quizAudioActive){
                recordPosition(cid,clip.group)
                recordSentenceListen(cid,clip.group)
                boostPassiveSentenceExpressions(opened!!.course,clip.group)
            }
        }
        playback=playback.copy(selected=clip.group,progress=progress,source=source,waiting=false,prompting=false,waitSeconds=0f,taskProgress=taskProgress(progress))
    }
    private fun finishContinuous(){
        sampleStudy()
        if(loopMode==PracticeLoop.LESSON){
            smartCues.onAutoAdvance(playback.selected,0,loopMode,drill,android.os.SystemClock.elapsedRealtime());cuesRevision++
            mediaDiscontinuity++;index=0;begin()
        }
        else if(loopMode==PracticeLoop.ALL_COURSES){changeCourse(1,true)}
        else {index=queue.size;stop();playback=playback.copy(selected=queue.last().group,progress=1f,taskProgress=if(timeline.spansSentences)1f else null)}
    }
    private fun seekContinuous(positionMs: Long){
        val paused=!playback.running||playback.paused
        if(positionMs>=mediaDurationMs){
            if(loopMode==PracticeLoop.LESSON){seekContinuous(0);return}
            finishContinuous();return
        }
        val audio=opened!!.lesson.continuous!!
        val absolute=((queue.first().sourceStart-audio.sourceStart)*1000).toLong()+positionMs.coerceAtLeast(0)
        audioStartToken++;releaseWaitLock();player.pause()
        // Re-prepare only after an explicit stop or after completing the task.
        if(player.playbackState==Player.STATE_IDLE){index=continuousClipIndex(queue,audio.sourceStart+absolute/1000.0);begin()}
        player.seekTo(absolute);studyMeter.reset(absolute)
        playback=playback.copy(running=true,paused=paused)
        updateContinuousPosition(absolute)
        if(!paused){ensurePlaybackService();playAudio()}
    }
    private fun enterWait(){sampleStudy();studyMeter.reset();val clip=queue.getOrNull(index)?:return
        if(index==queue.lastIndex&&!shadow&&!anyLoop){advance();return}
        val seconds=clipWaitSeconds(queue,index,drill,shadow,gap,anyLoop,speed).toFloat()
        waitTotal=seconds;studyWaitRemaining=seconds
        playback=playback.copy(progress=1f,waiting=true,prompting=false,source=-1.0,waitSeconds=seconds,taskProgress=taskProgress(1f,seconds))
        scheduleWait()
    }
    private fun advance(){
        sampleStudy();val previous=index
        val prevGroup=queue.getOrNull(previous)?.group
        val effectiveLoop=if(opened?.course?.id==PHRASEBOOK_COURSE_ID&&loopMode==PracticeLoop.ALL_COURSES)PracticeLoop.LESSON else loopMode
        index=nextClipIndex(queue,index,effectiveLoop);if(index<=previous)mediaDiscontinuity++
        if(index<queue.size){
            val nextGroup=queue[index].group
            if(prevGroup!=null){
                smartCues.onAutoAdvance(prevGroup,nextGroup,effectiveLoop,drill,android.os.SystemClock.elapsedRealtime());cuesRevision++
            }
            begin();return
        }
        if(effectiveLoop==PracticeLoop.ALL_COURSES){changeCourse(1,true);return}
        stop();playback=playback.copy(progress=1f,taskProgress=if(!loop&&timeline.spansSentences)1f else null)
    }
    private fun taskProgress(clipProgress: Float,waitLeft: Float?=null): Float? {
        if(loop||!timeline.spansSentences)return null
        val clip=queue.getOrNull(index)?:return 1f
        return timeline.progress(index,clip.duration*clipProgress.coerceIn(0f,1f),
            if(waitLeft==null)0.0 else (waitTotal-waitLeft).coerceAtLeast(0f).toDouble())
    }
    private fun refreshTimeline(){
        timeline=TaskTimeline(queue,drill,shadow,gap,!continuousActive&&loopMode==PracticeLoop.LESSON,speed)
        val group=queue.getOrNull(index)?.group?:queue.lastOrNull()?.group
        mediaOffset=if(loop)queue.indexOfFirst {it.group==group}.coerceAtLeast(0) else 0
        mediaTimeline=if(loop)TaskTimeline(queue.filter {it.group==group},drill,shadow,gap,true,speed) else timeline
        mediaChanged?.invoke()
        if(!playback.running)return
        if(playback.waiting&&!playback.prompting){
            val elapsedRatio=if(waitTotal>0)1f-playback.waitSeconds/waitTotal else 0f
            waitTotal=clipWaitSeconds(queue,index,drill,shadow,gap,anyLoop,speed).toFloat()
            playback=playback.copy(waitSeconds=waitTotal*(1f-elapsedRatio.coerceAtLeast(0f).coerceAtMost(1f)))
            studyWaitRemaining=playback.waitSeconds
            if(!playback.paused&&!courseChanging)scheduleWait()
        }
        playback=playback.copy(taskProgress=taskProgress(playback.progress,if(playback.waiting&&!playback.prompting)playback.waitSeconds else null))
    }
    override fun onCleared(){quizOpenJob?.cancel();quizPlayer?.release();quizPlayer=null;releaseWaitLock();listening.close();player.release();super.onCleared()}
}
