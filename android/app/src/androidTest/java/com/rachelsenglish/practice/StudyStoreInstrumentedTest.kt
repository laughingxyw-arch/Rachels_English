package com.rachelsenglish.practice

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.Assert.*

class StudyStoreInstrumentedTest {
 @Test fun writesAreMonotonicAndCacheBelongsToItsIdentity(){
  val target=InstrumentationRegistry.getInstrumentation().targetContext
  val isolated=object: android.content.ContextWrapper(target){
   override fun getDatabasePath(name: String)=super.getDatabasePath("sync-test-"+name)
   override fun openOrCreateDatabase(name: String,mode: Int,factory: android.database.sqlite.SQLiteDatabase.CursorFactory?,errorHandler: android.database.DatabaseErrorHandler?)=super.openOrCreateDatabase("sync-test-"+name,mode,factory,errorHandler)
  }
  target.deleteDatabase("sync-test-study-v1.db")
  val store=StudyStore(isolated)
  try {
   val row=StudyDay("2026-10-05","hLgMIwFeE88",65000,1000)
   store.write(listOf(row));store.write(listOf(row.copy(audioMs=60000,shadowMs=0)))
   assertEquals(row,store.read().single())
   val cached=listOf(StudyContribution("old-device",row))
   store.cacheRemote("first",cached);assertEquals(cached,store.readRemote("first"))
   assertTrue(store.readRemote("other").isEmpty())
   store.cacheRemote("other",emptyList());assertTrue(store.readRemote("first").isEmpty())
   val firstChunk=SavedChunk("hLgMIwFeE88",2,1000L)
   val secondChunk=SavedChunk("epfQlb_Tgco",0,2000L)
   store.saveChunk(firstChunk);store.saveChunk(secondChunk)
   assertEquals(listOf(secondChunk,firstChunk),store.readSavedChunks())
   store.removeChunk(secondChunk.courseId,secondChunk.sentenceId,deletedAt=3000L)
   assertEquals(listOf(firstChunk),store.readSavedChunks())
   assertEquals(2,store.readAllSavedChunks().size)
   assertEquals(3000L,store.readAllSavedChunks().first {it.courseId==secondChunk.courseId}.deletedAt)
   val parsed=Lesson.parse("""{"groups":[{"id":0,"start":0.0,"end":2.0,"audioFile":"g0.wav","lead":0.08,"duration":2.1,"zh":"怎么会呢？","spoken":"How c'm?","phrases":[{"text":"How come?","start":0.0,"end":2.0}]}],"drill":[{"group":0,"audioFile":"g0.wav","duration_seconds":2.1,"sourceStart":0.0,"lead":0.08,"whole":true,"repeats":3}]}""")
   assertEquals("How c'm?",parsed.groups.single().spoken)
  }finally{store.close();target.deleteDatabase("sync-test-study-v1.db")}
 }
}
