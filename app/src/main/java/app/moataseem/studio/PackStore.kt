package app.moataseem.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.media.MediaMetadataRetriever
import android.media.MediaExtractor
import android.media.MediaMuxer
import android.media.MediaFormat
import java.nio.ByteBuffer
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max

data class Sticker(val file:String, val sound:String?=null)
data class Pack(val id:String, val name:String, val publisher:String, val animated:Boolean, var version:String, val stickers:MutableList<Sticker>)

object PackStore {
 fun dir(c:Context,id:String)=File(File(c.filesDir,"packs").apply{mkdirs()},id)
 private fun file(c:Context,id:String)=File(dir(c,id),"pack.json")
 fun all(c:Context):List<Pack> = File(c.filesDir,"packs").listFiles()?.filter{it.isDirectory}?.mapNotNull{runCatching{read(c,it.name)}.getOrNull()} ?: emptyList()
 fun read(c:Context,id:String):Pack {
  val j=JSONObject(file(c,id).readText()); val a=j.optJSONArray("stickers")?:JSONArray(); val s=mutableListOf<Sticker>()
  for(i in 0 until a.length()){val x=a.getJSONObject(i);s.add(Sticker(x.getString("file"),x.optString("sound").takeIf{it.isNotBlank() && it!="null"}))}
  return Pack(j.getString("id"),j.getString("name"),j.getString("publisher"),j.optBoolean("animated"),j.optString("version"),s)
 }
 fun save(c:Context,p:Pack){
  val a=JSONArray();p.stickers.forEach{a.put(JSONObject().put("file",it.file).put("sound",it.sound?:JSONObject.NULL))}
  file(c,p.id).writeText(JSONObject().put("id",p.id).put("name",p.name).put("publisher",p.publisher).put("animated",p.animated).put("version",p.version).put("stickers",a).toString())
  c.contentResolver.notifyChange(Uri.parse("content://"+BuildConfig.CONTENT_PROVIDER_AUTHORITY+"/metadata"),null)
 }
 fun create(c:Context,n:String,pub:String,animated:Boolean):Pack{
  val id="pack_"+UUID.randomUUID().toString().replace("-","").take(18);val d=dir(c,id);d.mkdirs()
  val drawable=c.getDrawable(R.drawable.ic_launcher)!!
  val b=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888)
  val canvas=Canvas(b);drawable.setBounds(0,0,96,96);drawable.draw(canvas)
  FileOutputStream(File(d,"tray.png")).use{b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()
  return Pack(id,n,pub,animated,System.currentTimeMillis().toString(),mutableListOf()).also{save(c,it)}
 }
 fun setCover(c:Context,id:String,uri:Uri){
  val b=c.contentResolver.openInputStream(uri).use{BitmapFactory.decodeStream(it)}?:error("تعذر قراءة صورة الغلاف")
  val size=minOf(b.width,b.height);val x=(b.width-size)/2;val y=(b.height-size)/2
  val crop=Bitmap.createBitmap(b,x,y,size,size);val scaled=Bitmap.createScaledBitmap(crop,96,96,true)
  FileOutputStream(File(dir(c,id),"tray.png")).use{scaled.compress(Bitmap.CompressFormat.PNG,100,it)}
  b.recycle();if(crop!==b)crop.recycle();if(scaled!==crop&&scaled!==b)scaled.recycle()
  c.contentResolver.notifyChange(Uri.parse("content://"+BuildConfig.CONTENT_PROVIDER_AUTHORITY+"/metadata"),null)
 }
 fun add(c:Context,id:String,uri:Uri):Pack{
  val p=read(c,id);require(p.stickers.size<60){"الحد الأقصى 60 ملصقًا"}
  val name=display(c,uri);val ext=name.substringAfterLast('.',"").lowercase();val out=File(dir(c,id),"sticker_"+System.currentTimeMillis()+".webp")
  if(p.animated){
   require(ext=="webp"){"للحزمة المتحركة اختر ملف Animated WebP"}
   c.contentResolver.openInputStream(uri).use{requireNotNull(it).copyTo(out.outputStream())}
   require(out.length()<=500*1024){"حجم الملصق المتحرك يتجاوز 500KB"}
  }else{
   val b=c.contentResolver.openInputStream(uri).use{BitmapFactory.decodeStream(it)}?:error("تعذرت قراءة الصورة")
   val scale=max(512f/b.width,512f/b.height);val w=(b.width*scale).toInt().coerceAtLeast(512);val h=(b.height*scale).toInt().coerceAtLeast(512)
   val scaled=Bitmap.createScaledBitmap(b,w,h,true);val square=Bitmap.createBitmap(scaled,(w-512)/2,(h-512)/2,512,512)
   var q=88
   do{FileOutputStream(out).use{@Suppress("DEPRECATION") square.compress(Bitmap.CompressFormat.WEBP,q,it)};q-=8}while(out.length()>100*1024&&q>=40)
   b.recycle();if(scaled!==b)scaled.recycle();if(square!==scaled&&square!==b)square.recycle()
   require(out.length()<=100*1024){"الصورة أكبر من حد واتساب بعد الضغط"}
  }
  p.stickers.add(Sticker(out.name));p.version=System.currentTimeMillis().toString();save(c,p);return p
 }
 fun sound(c:Context,id:String,uri:Uri):Pack = soundAt(c,id,read(c,id).stickers.lastIndex,uri)

 fun soundAt(c:Context,id:String,index:Int,uri:Uri):Pack{
  val p=read(c,id);require(index in p.stickers.indices){"اختر ملصقًا أولًا"}
  val ext=display(c,uri).substringAfterLast('.',"").lowercase()
  require(ext=="opus"||ext=="m4a"||ext=="mp3"||ext=="aac"){"اختر ملف صوت OPUS أو M4A أو MP3 أو AAC"}
  val raw=File(dir(c,id),"raw_"+UUID.randomUUID()+"."+ext)
  c.contentResolver.openInputStream(uri).use{requireNotNull(it).copyTo(raw.outputStream())}
  val retriever=MediaMetadataRetriever()
  val duration:Long
  try{retriever.setDataSource(raw.absolutePath);duration=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?:0L}
  finally{runCatching{retriever.release()}}
  require(duration>0){"تعذر قراءة مدة الصوت"}
  val finalFile:File
  if(duration>10000L){
   val outExt=if(ext=="opus") "webm" else "m4a"
   finalFile=File(dir(c,id),"sound_"+System.currentTimeMillis()+"."+outExt)
   trimAudio(raw,finalFile,ext)
   raw.delete()
  }else{
   finalFile=File(dir(c,id),"sound_"+System.currentTimeMillis()+"."+ext)
   if(!raw.renameTo(finalFile)){raw.copyTo(finalFile,true);raw.delete()}
  }
  require(finalFile.length()<=256*1024){"الصوت بعد القص أكبر من 256KB"}
  val old=p.stickers[index].sound
  if(old!=null) File(dir(c,id),old).delete()
  p.stickers[index]=p.stickers[index].copy(sound=finalFile.name)
  p.version=System.currentTimeMillis().toString();save(c,p);return p
 }

 private fun trimAudio(input:File,output:File,sourceExt:String){
  val extractor=MediaExtractor()
  var muxer:MediaMuxer?=null
  try{
   extractor.setDataSource(input.absolutePath)
   var track=-1
   for(i in 0 until extractor.trackCount){
    val f=extractor.getTrackFormat(i)
    if(f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true){track=i;break}
   }
   require(track>=0){"لم يتم العثور على مسار صوت"}
   extractor.selectTrack(track)
   val format=extractor.getTrackFormat(track)
   val mime=format.getString(MediaFormat.KEY_MIME)?:error("صيغة صوت غير مدعومة")
   val outputFormat=if(sourceExt=="opus"){
    require(android.os.Build.VERSION.SDK_INT>=29){"قص OPUS تلقائيًا يحتاج Android 10 أو أحدث"}
    MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
   }else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
   muxer=MediaMuxer(output.absolutePath,outputFormat)
   muxer.addTrack(format)
   muxer.start()
   val buffer=ByteBuffer.allocate(1024*1024)
   val info=MediaMuxer.BufferInfo()
   while(true){
    buffer.clear()
    val size=extractor.readSampleData(buffer,0)
    if(size<0)break
    val time=extractor.sampleTime
    if(time<0 || time>10_000_000L)break
    info.offset=0;info.size=size;info.presentationTimeUs=time;info.flags=extractor.sampleFlags
    muxer.writeSampleData(0,buffer,info)
    if(!extractor.advance())break
   }
   muxer.stop()
  }finally{
   runCatching{muxer?.release()};runCatching{extractor.release()}
  }
  require(output.exists()&&output.length()>0){"تعذر قص الصوت تلقائيًا"}
 }

 fun removeSticker(c:Context,id:String,index:Int):Pack{
  val p=read(c,id);require(index in p.stickers.indices)
  val removed=p.stickers.removeAt(index)
  File(dir(c,id),removed.file).delete()
  removed.sound?.let{File(dir(c,id),it).delete()}
  p.version=System.currentTimeMillis().toString();save(c,p);return p
 }
 private fun display(c:Context,u:Uri):String{var n="file";c.contentResolver.query(u,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())n=it.getString(0)?:n};return n}
}