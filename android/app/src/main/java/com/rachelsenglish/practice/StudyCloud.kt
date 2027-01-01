package com.rachelsenglish.practice

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI

data class StudyContribution(val device: String,val row: StudyDay)
/** Merge per-installation monotonic counters, then aggregate. Retries cannot add time twice. */
fun mergeStudy(localDevice: String,local: List<StudyDay>,remote: List<StudyContribution>): List<StudyDay> {
    val shards=remote.associateBy {Triple(it.device,it.row.day,it.row.course)}.toMutableMap()
    for(row in local){val key=Triple(localDevice,row.day,row.course);val previous=shards[key]?.row
        shards[key]=StudyContribution(localDevice,row.copy(audioMs=maxOf(row.audioMs,previous?.audioMs?:0),shadowMs=maxOf(row.shadowMs,previous?.shadowMs?:0)))}
    return shards.values.groupBy {it.row.day to it.row.course}.map {(key,items)->StudyDay(key.first,key.second,items.sumOf {it.row.audioMs},items.sumOf {it.row.shadowMs})}
}
class StudyCloud(private val base: String=BuildConfig.CONTENT_BASE_URL, private val apiToken: String=BuildConfig.STUDY_API_TOKEN) {
    private fun requestPath(path: String,method: String,body: JSONObject?=null,allowUnavailable: Boolean=false): JSONObject? {
        val connection=URI(base.trimEnd('/')+path).toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout=15_000;connection.readTimeout=20_000;connection.instanceFollowRedirects=false
            connection.requestMethod=method
            if(apiToken.isNotBlank())connection.setRequestProperty("Authorization","Bearer $apiToken")
            if(body!=null){connection.doOutput=true;connection.setRequestProperty("Content-Type","application/json");connection.outputStream.use {it.write(body.toString().toByteArray(Charsets.UTF_8))}}
            val code=connection.responseCode
            if(allowUnavailable&&(code==404||code==405||code==503))return null
            check(code==200){"Sync unavailable"}
            return JSONObject(connection.inputStream.bufferedReader().use {it.readText()})
        }finally{connection.disconnect()}
    }
    private fun request(method: String,body: JSONObject?=null,offset: Int=0): JSONObject =
        requestPath("/api/study?offset=$offset",method,body)!!
    fun upload(device: String,rows: List<StudyDay>) {
        val batches=if(rows.isEmpty())listOf(emptyList()) else rows.chunked(100)
        for(batch in batches){val array=JSONArray();batch.forEach {array.put(JSONObject().put("day",it.day).put("course",it.course).put("audioMs",it.audioMs).put("shadowMs",it.shadowMs))}
            request("PUT",JSONObject().put("device",device).put("rows",array))}
    }
    fun download(): List<StudyContribution> {
        val rows=mutableListOf<StudyContribution>();var offset=0
        do {val body=request("GET",offset=offset);val array=body.getJSONArray("rows")
            for(i in 0 until array.length()){val r=array.getJSONObject(i);rows.add(StudyContribution(r.getString("device"),StudyDay(r.getString("day"),r.getString("course"),r.getLong("audioMs"),r.getLong("shadowMs"))))}
            offset=if(body.isNull("next"))-1 else body.getInt("next")
        }while(offset>=0)
        return rows
    }
    fun uploadChunks(chunks: List<SavedChunk>): Boolean {
        if(chunks.isEmpty())return true
        for(batch in chunks.chunked(200)){
            val array=JSONArray()
            batch.forEach {array.put(JSONObject().put("course",it.courseId).put("sentence",it.sentenceId).put("savedAt",it.savedAt).put("deletedAt",it.deletedAt))}
            if(requestPath("/api/chunks","PUT",JSONObject().put("chunks",array),allowUnavailable=true)==null)return false
        }
        return true
    }
    fun downloadChunks(): List<SavedChunk>? {
        val body=requestPath("/api/chunks","GET",allowUnavailable=true)?:return null
        val array=body.getJSONArray("chunks")
        return (0 until array.length()).map {i->
            val r=array.getJSONObject(i)
            SavedChunk(r.getString("course"),r.getInt("sentence"),r.getLong("savedAt"),r.optLong("deletedAt",0L))
        }
    }
    fun uploadTelemetry(device: String, version: String, platform: String, batch: TelemetryBatch): Boolean {
        if(batch.isEmpty)return true
        val usageArr=JSONArray()
        batch.usage.forEach {row->
            usageArr.put(JSONObject().put("day",row.day).put("event",row.event).put("count",row.count))
        }
        val errorArr=JSONArray()
        batch.errors.forEach {row->
            errorArr.put(JSONObject().put("ts",row.ts).put("kind",row.kind).put("detail",row.detail))
        }
        val payload=JSONObject()
            .put("device",device)
            .put("version",version)
            .put("platform",platform)
            .put("usage",usageArr)
            .put("errors",errorArr)
        return requestPath("/api/telemetry","PUT",payload,allowUnavailable=true)!=null
    }
}
