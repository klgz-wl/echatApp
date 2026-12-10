package yumo.achat.app.ui.imagevideo

import yumo.achat.core.backend.VisualTemplate

internal data class TemplatePlaybackEntry(val key:String,val url:String,val index:Int)

internal fun templatePlaybackWindow(templates:List<VisualTemplate>,page:Int,allowNext:Boolean):List<TemplatePlaybackEntry> {
 if(templates.isEmpty())return emptyList()
 return (if(allowNext && page<Int.MAX_VALUE-1)listOf(page,page+1) else listOf(page)).mapNotNull { index ->
  val template=templates[Math.floorMod(index,templates.size)]
  val media=template.toPreviewMedia() as? TemplatePreviewMedia.RemoteVideo ?: return@mapNotNull null
  TemplatePlaybackEntry("$index:${template.id}",media.url,index)
 }
}
