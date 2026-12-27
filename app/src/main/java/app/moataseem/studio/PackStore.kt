package app.moataseem.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.media.MediaMetadataRetriever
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
  val p=read(c,id);require(p.stickers.size<30){"الحد الأقصى 30 ملصقًا"}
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
 fun sound(c:Context,id:String,uri:Uri):Pack{
  val p=read(c,id);require(p.stickers.isNotEmpty()){"أضف ملصقًا أولًا"}
  val ext=display(c,uri).substringAfterLast('.',"").lowercase();require(ext=="opus"||ext=="m4a"){"الصوت يجب أن يكون OPUS أو M4A"}
  val out=File(dir(c,id),"sound_"+System.currentTimeMillis()+"."+ext)
  c.contentResolver.openInputStream(uri).use{requireNotNull(it).copyTo(out.outputStream())};require(out.length()<=256*1024){"الصوت أكبر من 256KB"}
  val r=MediaMetadataRetriever();try{r.setDataSource(c,Uri.fromFile(out));val ms=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?:0L;require(ms in 1..10000){"الصوت يجب ألا يتجاوز 10 ثوانٍ"}}finally{runCatching{r.release()}}
  val last=p.stickers.last();p.stickers[p.stickers.lastIndex]=last.copy(sound=out.name);p.version=System.currentTimeMillis().toString();save(c,p);return p
 }
 private fun display(c:Context,u:Uri):String{var n="file";c.contentResolver.query(u,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())n=it.getString(0)?:n};return n}
}