package com.rachelsenglish.practice

import org.json.JSONObject

data class Expression(val text: String, val phrase: String, val zh: String)
data class CourseExpression(val group: Int, val text: String, val phrase: String, val zh: String, val sentence: String = "", val sentenceZh: String = "", val zhSpan: String = "")
data class Course(val id: String, val title: String, val label: String, val cover: String, val version: String,
    val sha256: String, val bundle: String, val seconds: Int, val count: Int,
    val sourceUrl: String=courseSourceUrl(id,null),
    val expressions: List<CourseExpression> = emptyList(),
    val category: String = "",
    val series: String = "",
    val seriesTitle: String = "")
/** Catalogs without a source keep the original YouTube behavior. */
fun courseSourceUrl(id: String,source: String?): String {
    val fallback="https://www.youtube.com/watch?v=$id"
    return source?.takeIf { value -> runCatching {
        val uri=java.net.URI(value)
        uri.scheme=="https"&&!uri.host.isNullOrBlank()&&uri.userInfo==null
    }.getOrDefault(false) }?:fallback
}
const val PHRASEBOOK_COURSE_ID = "__phrasebook__"
const val EXPRESSION_QUIZ_COURSE_ID = "__expr_quiz__"

enum class ReadingMode(val label: String) {
    TEXT("听读"),
    REFLEX("反射")
}

data class Phrase(val text: String, val start: Double, val end: Double)
data class Sentence(
    val id: Int,
    val audioFile: String,
    val start: Double,
    val lead: Double,
    val duration: Double,
    val phrases: List<Phrase>,
    val translation: String,
    val cues: List<String>,
    val spoken: String = "",
    val expressions: List<Expression> = emptyList(),
    val originCourseId: String? = null,
    val originSentenceId: Int = id,
    val originCourseTitle: String = ""
)
data class DrillBlock(val group: Int, val audioFile: String, val duration: Double, val sourceStart: Double,
    val lead: Double, val whole: Boolean, val repeats: Int)
data class ContinuousAudio(val audioFile: String,val sourceStart: Double,val duration: Double)
data class Lesson(val groups: List<Sentence>, val drill: List<DrillBlock>,val continuous: ContinuousAudio?=null) {
    companion object {
        fun parse(raw: String): Lesson {
            val json=JSONObject(raw);val groups=json.getJSONArray("groups");val cues=json.optJSONArray("cues")
            val sentences=(0 until groups.length()).map { i ->
                val g=groups.getJSONObject(i);require(g.getInt("id")==i)
                val phrases=g.getJSONArray("phrases")
                Sentence(
                    id=i,
                    audioFile=g.getString("audioFile"),
                    start=g.getDouble("start"),
                    lead=g.getDouble("lead"),
                    duration=g.getDouble("duration"),
                    phrases=(0 until phrases.length()).map { val p=phrases.getJSONObject(it);Phrase(p.getString("text"),p.getDouble("start"),p.getDouble("end")) },
                    translation=g.optString("zh"),
                    cues=cues?.optJSONArray(i)?.let { a -> (0 until a.length()).map(a::getString) }?:emptyList(),
                    spoken=g.optString("spoken"),
                    expressions=g.optJSONArray("expressions")?.let { arr ->
                        (0 until arr.length()).mapNotNull { j ->
                            val e=arr.optJSONObject(j)?:return@mapNotNull null
                            val t=e.optString("text").trim();val p=e.optString("phrase").trim();val z=e.optString("zh").trim()
                            if(t.isNotEmpty()&&p.isNotEmpty()&&z.isNotEmpty()) Expression(t,p,z) else null
                        }
                    }?:emptyList()
                )
            }
            require(sentences.isNotEmpty() && sentences.size<=1000)
            val blocks=json.getJSONArray("drill")
            val drill=(0 until blocks.length()).map { i -> val b=blocks.getJSONObject(i)
                DrillBlock(b.getInt("group"),b.getString("audioFile"),b.getDouble("duration_seconds"),b.getDouble("sourceStart"),b.getDouble("lead"),b.getBoolean("whole"),b.getInt("repeats")) }
            sentences.forEach { require(safePath(it.audioFile)&&it.duration.isFinite()&&it.duration>0&&it.phrases.isNotEmpty()) }
            drill.forEach { require(it.group in sentences.indices&&safePath(it.audioFile)&&it.duration.isFinite()&&it.duration>0&&it.repeats in 1..20) }
            val continuous=json.optJSONObject("continuous")?.let { c ->
                ContinuousAudio(c.getString("audioFile"),c.getDouble("sourceStart"),c.getDouble("duration")).also {
                    require(safePath(it.audioFile)&&it.duration.isFinite()&&it.duration>0&&it.sourceStart.isFinite())
                    require(kotlin.math.abs(sentences.first().start-it.sourceStart)<.001)
                    require(sentences.zipWithNext().all { (a,b)->a.start<b.start })
                    require(sentences.last().start<it.sourceStart+it.duration)
                }
            }
            return Lesson(sentences,drill,continuous)
        }
    }
}
fun safePath(path: String)=path.isNotEmpty()&&!path.startsWith('/')&&!path.contains("..")&&!path.contains('\\')&&!path.contains(':')
data class Clip(val group: Int, val file: String, val duration: Double, val sourceStart: Double,
    val lead: Double, val whole: Boolean, val repeat: Int=1, val total: Int=1)
private val TRIVIAL_DRILL_PHRASES = setOf(
    "hi", "hey", "hello", "yeah", "yes", "no", "nope", "uh-huh", "uh huh", "uh-oh", "uh oh",
    "hmm", "mm", "mm-hmm", "okay", "ok", "oh", "ah", "huh", "clear", "thanks", "thank you",
    "bye", "bye-bye", "goodbye", "good-bye", "wow", "whoa", "sure", "right", "really", "what"
)

fun isTrivialDrillSentence(sentence: Sentence): Boolean {
    if (sentence.duration > 1.75) return false
    val normalized = sentence.phrases.joinToString(" ") { it.text }
        .lowercase()
        .replace(Regex("[^a-z\\s-]"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
    return normalized.isNotEmpty() && normalized in TRIVIAL_DRILL_PHRASES
}

fun practiceQueue(lesson: Lesson, selected: Int, drill: Boolean, all: Boolean, repeats: Int=3, skipFillers: Boolean=true): List<Clip> =
    if(drill) {
        val trivialIds = if (all && skipFillers) {
            lesson.groups.filter { it.id != selected && isTrivialDrillSentence(it) }.map { it.id }.toSet()
        } else emptySet()
        lesson.drill.filter { (if(all) it.group>=selected else it.group==selected) && it.group !in trivialIds }.flatMap { b ->
            (1..repeats.coerceIn(2,5)).map { Clip(b.group,b.audioFile,b.duration,b.sourceStart,b.lead,b.whole,it,repeats.coerceIn(2,5)) }
        }
    } else lesson.groups.filter { if(all) it.id>=selected else it.id==selected }.map { Clip(it.id,it.audioFile,it.duration,it.start,it.lead,true) }

enum class PracticeLoop(val label: String) { OFF("关闭"), SENTENCE("单句"), LESSON("整集"), ALL_COURSES("全部课程") }
fun nextClipIndex(queue: List<Clip>,index: Int,loop: Boolean): Int {
    val group=queue.getOrNull(index)?.group
    return if(loop&&group!=null&&queue.getOrNull(index+1)?.group!=group)queue.indexOfFirst {it.group==group} else index+1
}
fun nextClipIndex(queue: List<Clip>,index: Int,mode: PracticeLoop): Int =when(mode){
    PracticeLoop.OFF, PracticeLoop.ALL_COURSES->index+1
    PracticeLoop.SENTENCE->nextClipIndex(queue,index,true)
    PracticeLoop.LESSON->if(index==queue.lastIndex)0 else index+1
}

/** Virtual boundaries only: playback continues through the same PCM file. */
fun continuousQueue(lesson: Lesson,selected: Int): List<Clip> {
    val audio=lesson.continuous?:return emptyList()
    return lesson.groups.drop(selected).map { sentence ->
        val end=lesson.groups.getOrNull(sentence.id+1)?.start?:audio.sourceStart+audio.duration
        Clip(sentence.id,audio.audioFile,end-sentence.start,sentence.start,0.0,true)
    }
}
fun continuousClipIndex(queue: List<Clip>,source: Double): Int {
    if(queue.isEmpty())return 0
    var low=0;var high=queue.lastIndex
    while(low<high){val mid=(low+high+1)/2;if(queue[mid].sourceStart<=source)low=mid else high=mid-1}
    return low
}
