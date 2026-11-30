package yumo.achat.app.ui.live
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class LiveHistoryProtocolTest {
 @Test fun cursorKeepsIntegerAsOpaqueTextAndAllowsEmptyIntermediatePage(){
  val page=parseLiveReplayPage(JSONObject("""{"items":[],"has_more":true,"next_cursor":12}"""))
  assertEquals("12",page.cursor);assertTrue(page.hasMore);assertTrue(page.items.isEmpty())
 }
 @Test fun booleanCursorCannotMasqueradeAsOpaqueToken(){
  assertThrows(Exception::class.java){parseLiveReplayPage(JSONObject("""{"items":[],"has_more":true,"next_cursor":true}"""))}
 }
 @Test fun detailRejectsForeignSessionAndDuplicateSequence(){
  val foreign=JSONObject("""{"session_id":"other","replay_status":"ready"}""")
  assertThrows(Exception::class.java){parseLiveReplayDetail(foreign,LiveReplayItem("r","s",null,null))}
  val duplicate=JSONObject("""{"session_id":"s","replay_status":"ready","entries":[{"id":"e1","session_id":"s","seq":1,"play_instance_id":"p1","asset_version_id":"a","started_at":"t"},{"id":"e2","session_id":"s","seq":1,"play_instance_id":"p2","asset_version_id":"a","started_at":"t"}],"assets":[{"asset_version_id":"a","duration_ms":2,"media_grant":"g"}]}""")
  assertThrows(Exception::class.java){parseLiveReplayDetail(duplicate,LiveReplayItem("r","s",null,null))}
 }
}
