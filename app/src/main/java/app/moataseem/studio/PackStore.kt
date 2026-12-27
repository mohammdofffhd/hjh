package app.moataseem.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.media.MediaMetadataRetriever
import android.media.MediaExtractor
import android.media.MediaMuxer
import android.media.MediaFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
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
data class Pack(val id:String, val name:String, val publisher:String, var animated:Boolean, var version:String, val stickers:MutableList<Sticker>)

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
 fun requiresAnimatedPack(c:Context,uri:Uri):Boolean =
  AnimatedWebpEncoder.isVideo(c,uri) || AnimatedWebpEncoder.isGif(c,uri) || AnimatedWebpEncoder.isAnimatedWebp(c,uri)

 fun convertToAnimated(c:Context,id:String):Pack{
  val p=read(c,id)
  if(p.animated)return p
  val directory=dir(c,id)
  val converted=mutableListOf<Pair<File,File>>()
  try{
   p.stickers.forEachIndexed{index,sticker->
    val source=File(directory,sticker.file)
    val temp=File(directory,"convert_"+index+"_"+UUID.randomUUID()+".webp")
    AnimatedWebpEncoder.fromStillFile(source,temp)
    require(temp.length()<=500*1024){"تعذر تحويل الملصق ${index+1} إلى متحرك ضمن حد الحجم"}
    converted.add(source to temp)
   }
   converted.forEach{(source,temp)->
    val backup=File(directory,source.name+".before-animation")
    source.copyTo(backup,true)
    try{
     temp.copyTo(source,true)
    }catch(e:Exception){
     backup.copyTo(source,true)
     throw e
    }finally{backup.delete()}
   }
  }catch(e:Exception){
   converted.forEach{(source,temp)->temp.delete()}
   throw e
  }
  p.animated=true
  p.version=System.currentTimeMillis().toString()
  save(c,p)
  return p
 }

 fun add(c:Context,id:String,uri:Uri):Pack{
  val p=read(c,id)
  require(p.stickers.size<60){"الحد الأقصى 60 ملصقًا"}
  val name=display(c,uri)
  val ext=name.substringAfterLast('.',"").lowercase()
  val out=File(dir(c,id),"sticker_"+System.currentTimeMillis()+"_"+UUID.randomUUID().toString().take(5)+".webp")

  if(!p.animated && requiresAnimatedPack(c,uri)){
   error("هذا ملف متحرك. حوّل نوع الحزمة إلى متحركة أولًا حتى لا تختلط الملصقات الثابتة والمتحركة")
  }

  if(p.animated){
   when{
    AnimatedWebpEncoder.isVideo(c,uri)->AnimatedWebpEncoder.fromVideo(c,uri,out)
    AnimatedWebpEncoder.isGif(c,uri)->AnimatedWebpEncoder.fromGif(c,uri,out)
    ext=="webp" && AnimatedWebpEncoder.isAnimatedWebp(c,uri)->{
     c.contentResolver.openInputStream(uri).use{requireNotNull(it).copyTo(out.outputStream())}
    }
    else->{
     val temp=File(dir(c,id),"source_"+UUID.randomUUID()+"."+ext.ifBlank{"img"})
     try{
      c.contentResolver.openInputStream(uri).use{requireNotNull(it).copyTo(temp.outputStream())}
      AnimatedWebpEncoder.fromStillFile(temp,out)
     }finally{temp.delete()}
    }
   }
   require(AnimatedWebpEncoder.isAnimatedWebpFile(out)){"الملف الناتج ليس Animated WebP صالحًا"}
   require(out.length()<=500*1024){"حجم الملصق المتحرك يتجاوز 500KB"}
  }else{
   val b=c.contentResolver.openInputStream(uri).use{BitmapFactory.decodeStream(it)}?:error("تعذرت قراءة الصورة")
   val scale=max(512f/b.width,512f/b.height)
   val w=(b.width*scale).toInt().coerceAtLeast(512)
   val h=(b.height*scale).toInt().coerceAtLeast(512)
   val scaled=Bitmap.createScaledBitmap(b,w,h,true)
   val square=Bitmap.createBitmap(scaled,(w-512)/2,(h-512)/2,512,512)
   var q=88
   do{
    FileOutputStream(out).use{@Suppress("DEPRECATION") square.compress(Bitmap.CompressFormat.WEBP,q,it)}
    q-=8
   }while(out.length()>100*1024&&q>=40)
   b.recycle()
   if(scaled!==b)scaled.recycle()
   if(square!==scaled&&square!==b)square.recycle()
   require(out.length()<=100*1024){"الصورة أكبر من حد واتساب بعد الضغط"}
  }
  p.stickers.add(Sticker(out.name))
  p.version=System.currentTimeMillis().toString()
  save(c,p)
  return p
 }
 fun sound(c:Context,id:String,uri:Uri):Pack = soundAt(c,id,read(c,id).stickers.lastIndex,uri)

 fun soundAt(c:Context,id:String,index:Int,uri:Uri):Pack{
  val p=read(c,id);require(index in p.stickers.indices){"اختر ملصقًا أولًا"}
  val raw=File(dir(c,id),"raw_"+UUID.randomUUID()+".audio")
  c.contentResolver.openInputStream(uri).use{requireNotNull(it).copyTo(raw.outputStream())}
  val finalFile=File(dir(c,id),"sound_"+System.currentTimeMillis()+".m4a")
  try{
   transcodeAndTrimToM4a(raw,finalFile)
   require(finalFile.length()<=256*1024){"الصوت بعد القص أكبر من 256KB"}
  }catch(e:Exception){
   raw.delete();finalFile.delete();throw e
  }
  raw.delete()
  val old=p.stickers[index].sound
  if(old!=null) File(dir(c,id),old).delete()
  p.stickers[index]=p.stickers[index].copy(sound=finalFile.name)
  p.version=System.currentTimeMillis().toString();save(c,p);return p
 }

 // Decode and re-encode to an AAC/M4A sound that WhatsApp accepts.
 // PCM is capped at ten seconds, so longer recordings are trimmed automatically.
 private fun transcodeAndTrimToM4a(input:File,output:File){
  val extractor=MediaExtractor()
  var decoder:MediaCodec?=null
  var encoder:MediaCodec?=null
  var muxer:MediaMuxer?=null
  var muxerStarted=false
  try{
   extractor.setDataSource(input.absolutePath)
   var track=-1
   for(i in 0 until extractor.trackCount){
    val f=extractor.getTrackFormat(i)
    if(f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true){track=i;break}
   }
   require(track>=0){"لم يتم التعرف على ملف الصوت"}
   extractor.selectTrack(track)
   val inputFormat=extractor.getTrackFormat(track)
   val mime=inputFormat.getString(MediaFormat.KEY_MIME)?:error("صيغة الصوت غير مدعومة")
   val sampleRate=(if(inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 48000).coerceIn(8000,48000)
   val channels=(if(inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1).coerceIn(1,2)

   decoder=MediaCodec.createDecoderByType(mime)
   decoder.configure(inputFormat,null,null,0)
   decoder.start()

   val audioOut=MediaFormat.createAudioFormat("audio/mp4a-latm",sampleRate,channels).apply{
    setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC)
    setInteger(MediaFormat.KEY_BIT_RATE,if(channels==1)64000 else 96000)
    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,32768)
   }
   encoder=MediaCodec.createEncoderByType("audio/mp4a-latm")
   encoder.configure(audioOut,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE)
   encoder.start()
   muxer=MediaMuxer(output.absolutePath,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

   val decInfo=MediaCodec.BufferInfo()
   val encInfo=MediaCodec.BufferInfo()
   var decoderInputDone=false
   var decoderOutputDone=false
   var encoderInputDone=false
   var encoderOutputDone=false
   var pendingDecoderIndex=-1
   var pendingOffset=0
   var firstPts:Long?=null
   var totalPcmBytes=0L
   var outputTrack=-1
   val frameBytes=channels*2
   val maxPcmBytes=sampleRate.toLong()*frameBytes.toLong()*9_500L/1_000L
   var loops=0

   while(!encoderOutputDone && loops<100000){
    loops++
    var didWork=false

    if(!decoderInputDone){
     val inputIndex=decoder.dequeueInputBuffer(0)
     if(inputIndex>=0){
      val buffer=decoder.getInputBuffer(inputIndex)?:error("تعذر تجهيز الصوت")
      buffer.clear()
      val sampleTime=extractor.sampleTime
      if(totalPcmBytes>=maxPcmBytes || sampleTime<0 || sampleTime>=10_000_000L){
       decoder.queueInputBuffer(inputIndex,0,0,if(sampleTime>0)sampleTime else 10_000_000L,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
       decoderInputDone=true
      }else{
       val size=extractor.readSampleData(buffer,0)
       if(size<0){
        decoder.queueInputBuffer(inputIndex,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        decoderInputDone=true
       }else{
        decoder.queueInputBuffer(inputIndex,0,size,sampleTime,extractor.sampleFlags)
        extractor.advance()
       }
      }
      didWork=true
     }
    }

    if(pendingDecoderIndex<0 && !decoderOutputDone){
     val index=decoder.dequeueOutputBuffer(decInfo,0)
     if(index>=0){
      pendingDecoderIndex=index
      pendingOffset=0
      didWork=true
     }else if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
      didWork=true
     }
    }

    if(pendingDecoderIndex>=0){
     val infoSize=decInfo.size
     val isEos=(decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0
     if(infoSize>0 && totalPcmBytes<maxPcmBytes){
      val encoderInputIndex=encoder.dequeueInputBuffer(0)
      if(encoderInputIndex>=0){
       val source=decoder.getOutputBuffer(pendingDecoderIndex)?:error("تعذر قراءة الصوت")
       val target=encoder.getInputBuffer(encoderInputIndex)?:error("تعذر تجهيز الصوت")
       target.clear()
       val remaining=infoSize-pendingOffset
       var copySize=minOf(remaining,target.remaining(),(maxPcmBytes-totalPcmBytes).toInt())
       copySize-=copySize%frameBytes
       if(copySize>0){
        val part=source.duplicate()
        part.position(decInfo.offset+pendingOffset)
        part.limit(decInfo.offset+pendingOffset+copySize)
        target.put(part)
        val base=firstPts?:decInfo.presentationTimeUs.also{firstPts=it}
        val frameOffset=pendingOffset/frameBytes
        val pts=(decInfo.presentationTimeUs-base).coerceAtLeast(0L)+(frameOffset.toLong()*1_000_000L/sampleRate)
        encoder.queueInputBuffer(encoderInputIndex,0,copySize,pts,0)
        totalPcmBytes+=copySize
        pendingOffset+=copySize
        didWork=true
       }else{
        encoder.queueInputBuffer(encoderInputIndex,0,0,decInfo.presentationTimeUs,0)
        didWork=true
       }
       if(pendingOffset>=infoSize || totalPcmBytes>=maxPcmBytes){
        decoder.releaseOutputBuffer(pendingDecoderIndex,false)
        pendingDecoderIndex=-1
        if(isEos)decoderOutputDone=true
       }
      }
     }else{
      decoder.releaseOutputBuffer(pendingDecoderIndex,false)
      pendingDecoderIndex=-1
      if(isEos)decoderOutputDone=true
      didWork=true
     }
    }

    if(decoderOutputDone && !encoderInputDone){
     val inputIndex=encoder.dequeueInputBuffer(0)
     if(inputIndex>=0){
      val pts=totalPcmBytes/frameBytes*1_000_000L/sampleRate
      encoder.queueInputBuffer(inputIndex,0,0,pts,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
      encoderInputDone=true
      didWork=true
     }
    }

    val encodedIndex=encoder.dequeueOutputBuffer(encInfo,0)
    when{
     encodedIndex==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED->{
      outputTrack=muxer.addTrack(encoder.outputFormat)
      muxer.start()
      muxerStarted=true
      didWork=true
     }
     encodedIndex>=0->{
      val encoded=encoder.getOutputBuffer(encodedIndex)
      if(encInfo.size>0){
       require(muxerStarted && encoded!=null){"تعذر إنشاء ملف الصوت"}
       encoded!!.position(encInfo.offset)
       encoded.limit(encInfo.offset+encInfo.size)
       muxer.writeSampleData(outputTrack,encoded,encInfo)
      }
      if((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0)encoderOutputDone=true
      encoder.releaseOutputBuffer(encodedIndex,false)
      didWork=true
     }
    }
    if(!didWork)Thread.yield()
   }
   require(encoderOutputDone && muxerStarted){"تعذر قص الصوت أو تحويله. جرّب ملفًا صوتيًا آخر"}
   muxer?.stop()
   muxerStarted=false
   require(output.exists() && output.length()>0){"تعذر إنشاء ملف الصوت الناتج"}
   Mp4AudioSanitizer.removeEditList(output)
  }finally{
   runCatching{decoder?.stop()};runCatching{decoder?.release()}
   runCatching{encoder?.stop()};runCatching{encoder?.release()}
   if(muxerStarted)runCatching{muxer?.stop()}
   runCatching{muxer?.release()}
   runCatching{extractor.release()}
  }
 }

 fun validateForWhatsApp(c:Context,id:String){
  val p=read(c,id)
  require(p.name.isNotBlank() && p.name.length<=128){"اسم الحزمة يجب أن يكون من 1 إلى 128 حرفًا"}
  require(p.publisher.isNotBlank() && p.publisher.length<=128){"اسم الناشر يجب ألا يتجاوز 128 حرفًا"}
  require(p.stickers.size in 3..60){"الحزمة تحتاج من 3 إلى 60 ملصقًا"}

  val directory=dir(c,id)
  val tray=File(directory,"tray.png")
  require(tray.isFile && tray.length()<=50*1024){"صورة غلاف الحزمة غير صالحة أو أكبر من 50KB"}
  val trayBounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
  BitmapFactory.decodeFile(tray.absolutePath,trayBounds)
  require(trayBounds.outWidth in 24..512 && trayBounds.outHeight in 24..512){"أبعاد صورة الغلاف يجب أن تكون بين 24 و512 بكسل"}

  p.stickers.forEachIndexed{index,sticker->
   val image=File(directory,sticker.file)
   val maxSize=if(p.animated)500*1024L else 100*1024L
   require(image.isFile && image.length() in 1..maxSize){"الملصق المحدد غير صالح أو حجمه أكبر من الحد المسموح"}
   val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
   BitmapFactory.decodeFile(image.absolutePath,bounds)
   require(bounds.outWidth==512 && bounds.outHeight==512){"الملصق المحدد يجب أن يكون 512×512"}
   if(p.animated){
    require(AnimatedWebpEncoder.isAnimatedWebpFile(image)){"الملصق المتحرك لا يحتوي على إطارات حركة صالحة"}
   }else{
    require(!AnimatedWebpEncoder.isAnimatedWebpFile(image)){"لا يمكن إضافة ملصق متحرك إلى حزمة ثابتة"}
   }

   sticker.sound?.let{name->
    require(name.length<=128 && !name.contains('/') && !name.contains("..")){"اسم ملف الصوت غير صالح"}
    require(name.endsWith(".opus") || name.endsWith(".m4a")){"صيغة صوت الملصق غير مدعومة. أعد إرفاق الصوت من داخل التطبيق"}
    val sound=File(directory,name)
    require(sound.isFile && sound.length() in 1..(256*1024L)){"ملف صوت الملصق المحدد غير صالح أو أكبر من 256KB"}
    val header=ByteArray(minOf(64L,sound.length()).toInt())
    sound.inputStream().use{it.read(header)}
    if(name.endsWith(".m4a")){
     require(header.size>=8 && String(header,4,4,Charsets.US_ASCII)=="ftyp"){"ملف الصوت M4A ليس بصيغة MP4/AAC صحيحة"}
     Mp4AudioSanitizer.removeEditList(sound)
     require(!Mp4AudioSanitizer.hasEditList(sound)){"ملف M4A يحتوي على Edit List لا يقبله واتساب"}
    }else{
     require(header.size>=36 && String(header,0,4,Charsets.US_ASCII)=="OggS" && String(header,28,8,Charsets.US_ASCII)=="OpusHead"){"ملف OPUS يجب أن يكون داخل حاوية OGG"}
    }
    val retriever=MediaMetadataRetriever()
    val duration=try{
     retriever.setDataSource(sound.absolutePath)
     retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?:0L
    }finally{runCatching{retriever.release()}}
    require(duration in 1..10_000L){"صوت الملصق المحدد يجب ألا يتجاوز 10 ثوانٍ"}
   }
  }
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