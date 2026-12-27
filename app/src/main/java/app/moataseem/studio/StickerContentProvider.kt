package app.moataseem.studio

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

class StickerContentProvider:ContentProvider(){
 override fun onCreate()=true
 override fun query(uri:Uri,projection:Array<out String>?,selection:String?,selectionArgs:Array<out String>?,sortOrder:String?):Cursor{
  val x=uri.pathSegments
  if(x.size==1&&x[0]=="metadata"){
   val c=MatrixCursor(arrayOf("sticker_pack_identifier","sticker_pack_name","sticker_pack_publisher","sticker_pack_icon","android_play_store_link","ios_app_download_link","sticker_pack_publisher_email","sticker_pack_publisher_website","sticker_pack_privacy_policy_website","sticker_pack_license_agreement_website","image_data_version","whatsapp_will_not_cache_stickers","animated_sticker_pack"))
   PackStore.all(context!!).forEach{c.addRow(arrayOf(it.id,it.name,it.publisher,"tray.png",null,null,null,null,null,null,it.version,0,if(it.animated)1 else 0))}
   return c
  }
  if(x.size==2&&x[0]=="metadata"){
   val c=MatrixCursor(arrayOf("sticker_pack_identifier","sticker_pack_name","sticker_pack_publisher","sticker_pack_icon","android_play_store_link","ios_app_download_link","sticker_pack_publisher_email","sticker_pack_publisher_website","sticker_pack_privacy_policy_website","sticker_pack_license_agreement_website","image_data_version","whatsapp_will_not_cache_stickers","animated_sticker_pack"))
   PackStore.all(context!!).filter{it.id==x[1]}.forEach{c.addRow(arrayOf(it.id,it.name,it.publisher,"tray.png",null,null,null,null,null,null,it.version,0,if(it.animated)1 else 0))}
   return c
  }
  if(x.size==2&&x[0]=="stickers"){
   val c=MatrixCursor(arrayOf("sticker_file_name","sticker_emoji","sticker_accessibility_text","sticker_sound_file_name"))
   runCatching{PackStore.read(context!!,x[1])}.getOrNull()?.stickers?.forEach{c.addRow(arrayOf(it.file,"😀","Sticker",it.sound))}
   return c
  }
  throw IllegalArgumentException("Unknown URI: "+uri)
 }
 override fun openFile(uri:Uri,mode:String):ParcelFileDescriptor{
  val x=uri.pathSegments;if(x.size!=3||x[0]!="stickers_asset")throw FileNotFoundException(uri.toString())
  val d=PackStore.dir(context!!,x[1]);val f=File(d,x[2]);if(!f.isFile||!f.canonicalPath.startsWith(d.canonicalPath))throw FileNotFoundException(uri.toString())
  return ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY)
 }
 override fun getType(uri:Uri):String=when{uri.lastPathSegment.orEmpty().endsWith(".opus")->"audio/ogg";uri.lastPathSegment.orEmpty().endsWith(".m4a")->"audio/mp4";uri.lastPathSegment.orEmpty().endsWith(".png")->"image/png";else->"image/webp"}
 override fun insert(uri:Uri,values:ContentValues?)=null
 override fun delete(uri:Uri,selection:String?,selectionArgs:Array<out String>?)=0
 override fun update(uri:Uri,values:ContentValues?,selection:String?,selectionArgs:Array<out String>?)=0
}