package yumo.achat.app.ui.imagevideo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import yumo.achat.core.backend.VisualTemplate

class TemplatePlaybackWindowTest {
 private fun template(id:String,mime:String="video/mp4",url:String="https://example.test/$id.mp4") =
  VisualTemplate(id,null,null,id,url,"",mime,720,1280,5,0,1,2)
 @Test fun coldWindowOnlyContainsCurrentAndWarmWindowWrapsNext() {
  val templates=listOf(template("a"),template("b"))
  assertEquals(listOf(11),templatePlaybackWindow(templates,11,false).map{it.index})
  val warm=templatePlaybackWindow(templates,11,true)
  assertEquals(listOf(11,12),warm.map{it.index})
  assertEquals(listOf("https://example.test/b.mp4","https://example.test/a.mp4"),warm.map{it.url})
 }
 @Test fun imagesAndBlankVideosNeverEnterBuffer() {
  assertTrue(templatePlaybackWindow(listOf(template("image","image/webp"),template("blank",url="")),0,true).isEmpty())
 }
 @Test fun pageIdentityChangesAcrossCyclesEvenForSameTemplate() {
  val templates=listOf(template("a"))
  assertTrue(templatePlaybackWindow(templates,0,false).single().key != templatePlaybackWindow(templates,1,false).single().key)
 }
}
