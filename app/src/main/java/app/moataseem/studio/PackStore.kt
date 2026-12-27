package app.moataseem.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.media.AudioFormat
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
import java.io.ByteArrayOutputStream
import java.io.BufferedOutputStream
import org.concentus.OpusEncoder
import org.concentus.OpusApplication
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
  var finalFile:File?=null
  try{
   c.contentResolver.openInputStream(uri).use{requireNotNull(it){"تعذر فتح ملف الصوت"}.copyTo(raw.outputStream())}
   require(raw.isFile && raw.length()>0L){"ملف الصوت فارغ"}

   // Detect real Ogg/Opus by its container signature, never by the picked filename.
   // The bytes are retained unchanged so WhatsApp receives genuine Ogg Opus.
   val sourceName=runCatching{display(c,uri)}.getOrDefault("unknown")
   val isOggOpus=isOggOpusFile(raw)
   val magic=raw.inputStream().use{input->ByteArray(4).also{input.read(it)}}
   ProviderDiagnostics.log(c,"SOUND_IMPORT_SOURCE name=$sourceName bytes=${raw.length()} magic=${String(magic,Charsets.US_ASCII)} opusHead=${if(isOggOpus) "YES" else "NO"}")
   require(!sourceName.endsWith(".opus",ignoreCase=true) || isOggOpus){
    "الملف المختار اسمه OPUS لكنه لا يحتوي على Ogg Opus صالح. اختر ملف OPUS الأصلي غير المحوّل."
   }

   val target=File(dir(c,id),"sound_"+System.currentTimeMillis()+"_"+UUID.randomUUID().toString().take(6)+".opus")
   finalFile=target
   if(isOggOpus){
    require(raw.length() in 1..(256*1024L)){"ملف OPUS أكبر من الحد المسموح (256KB)"}
    raw.copyTo(target,true)
    val duration=oggOpusDurationMs(target)
    require(duration in 1..10_000L){"مدة صوت OPUS يجب أن تكون من 1 إلى 10 ثوانٍ"}
    ProviderDiagnostics.log(c,"SOUND_IMPORT_SAVED format=OGG_OPUS file=${target.name} bytes=${target.length()} durationMs=$duration")
   }else{
    transcodeAndTrimToOggOpus(raw,target)
    require(target.length() in 1..(256*1024L)){"تعذر ضغط الصوت إلى الحد المسموح (256KB). جرّب صوتًا أقصر"}
    val duration=oggOpusDurationMs(target)
    require(duration in 1..10_000L){"مدة الصوت الناتج يجب ألا تتجاوز 10 ثوانٍ"}
   }
  }catch(e:Exception){
   raw.delete();finalFile?.delete()
   throw e
  }finally{
   raw.delete()
  }
  val ready= requireNotNull(finalFile)
  val old=p.stickers[index].sound
  if(old!=null) File(dir(c,id),old).delete()
  p.stickers[index]=p.stickers[index].copy(sound=ready.name)
  p.version=System.currentTimeMillis().toString();save(c,p);return p
 }

 // Any audio container supported by Android's decoder is decoded to PCM, downmixed to
 // mono, trimmed to 9.5 seconds, and encoded as AAC-LC in an M4A without an edit list.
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
    val format=extractor.getTrackFormat(i)
    if(format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true){track=i;break}
   }
   require(track>=0){"لم يتم التعرف على ملف الصوت"}
   extractor.selectTrack(track)
   val inputFormat=extractor.getTrackFormat(track)
   val mime=inputFormat.getString(MediaFormat.KEY_MIME)?:error("ترميز الصوت الأصلي غير معروف")
   decoder=try{
    MediaCodec.createDecoderByType(mime)
   }catch(e:Exception){
    throw IllegalArgumentException("جهازك لا يدعم فك ترميز هذا النوع من الصوت ($mime). جرّب MP3 أو M4A أو OPUS أو WAV",e)
   }
   decoder.configure(inputFormat,null,null,0)
   decoder.start()

   var pcmSampleRate=0
   var pcmChannels=0
   var pcmEncoding=AudioFormat.ENCODING_PCM_16BIT
   var maxPcmBytes=0L
   var encoderReady=false
   var decoderInputDone=false
   var decoderOutputDone=false
   var encoderInputDone=false
   var encoderOutputDone=false
   var pendingPcm=ByteArray(0)
   var pendingOffset=0
   var decodedPcmBytes=0L
   var encodedPcmBytes=0L
   var outputTrack=-1
   var loops=0

   fun ensureEncoderReady(){
    if(encoderReady)return
    val decodedFormat=decoder!!.outputFormat
    pcmSampleRate=decodedFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    pcmChannels=decodedFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
    pcmEncoding=runCatching{decodedFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)}.getOrDefault(AudioFormat.ENCODING_PCM_16BIT)
    require(pcmSampleRate in 8000..48000){"معدل العينة الناتج من الصوت غير مدعوم"}
    require(pcmChannels in 1..8){"عدد قنوات الصوت غير مدعوم"}
    maxPcmBytes=pcmSampleRate.toLong()*2L*9_500L/1_000L

    val outputFormat=MediaFormat.createAudioFormat("audio/mp4a-latm",pcmSampleRate,1).apply{
     setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC)
     setInteger(MediaFormat.KEY_BIT_RATE,48_000)
     setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,16_384)
    }
    val created=try{
     MediaCodec.createEncoderByType("audio/mp4a-latm")
    }catch(e:Exception){
     throw IllegalStateException("جهازك لا يدعم إنشاء صوت AAC المطلوب لواتساب",e)
    }
    try{
     created.configure(outputFormat,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE)
     created.start()
    }catch(e:Exception){
     runCatching{created.release()}
     throw e
    }
    encoder=created
    muxer=MediaMuxer(output.absolutePath,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    encoderReady=true
   }

   val decInfo=MediaCodec.BufferInfo()
   val encInfo=MediaCodec.BufferInfo()
   while(!encoderOutputDone && loops<100_000){
    loops++
    var didWork=false

    if(!decoderInputDone){
     val inputIndex=decoder!!.dequeueInputBuffer(0)
     if(inputIndex>=0){
      val buffer=decoder!!.getInputBuffer(inputIndex)?:error("تعذر تجهيز ملف الصوت")
      buffer.clear()
      val sampleTime=extractor.sampleTime
      if(sampleTime<0L || sampleTime>=10_000_000L){
       decoder!!.queueInputBuffer(inputIndex,0,0,10_000_000L,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
       decoderInputDone=true
      }else{
       val size=extractor.readSampleData(buffer,0)
       if(size<0){
        decoder!!.queueInputBuffer(inputIndex,0,0,0L,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        decoderInputDone=true
       }else{
        decoder!!.queueInputBuffer(inputIndex,0,size,sampleTime,extractor.sampleFlags)
        extractor.advance()
       }
      }
      didWork=true
     }
    }

    val activeEncoder=encoder
    if(activeEncoder!=null && pendingOffset<pendingPcm.size){
     val inputIndex=activeEncoder.dequeueInputBuffer(0)
     if(inputIndex>=0){
      val target=activeEncoder.getInputBuffer(inputIndex)?:error("تعذر تجهيز الصوت للتحويل")
      target.clear()
      var size=minOf(pendingPcm.size-pendingOffset,target.remaining())
      size-=size%2
      require(size>0){"تعذر تجهيز بيانات الصوت للتحويل"}
      target.put(pendingPcm,pendingOffset,size)
      val pts=encodedPcmBytes*1_000_000L/(pcmSampleRate.toLong()*2L)
      activeEncoder.queueInputBuffer(inputIndex,0,size,pts,0)
      pendingOffset+=size
      encodedPcmBytes+=size
      if(pendingOffset>=pendingPcm.size){
       pendingPcm=ByteArray(0);pendingOffset=0
      }
      didWork=true
     }
    }

    if(pendingPcm.isEmpty() && !decoderOutputDone){
     val index=decoder!!.dequeueOutputBuffer(decInfo,10_000)
     when{
      index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED->{
       ensureEncoderReady()
       didWork=true
      }
      index==MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED->{didWork=true}
      index>=0->{
       if(decInfo.size>0 && decodedPcmBytes<maxPcmBytes){
        if(!encoderReady)ensureEncoderReady()
        val source=decoder!!.getOutputBuffer(index)?:error("تعذر قراءة الصوت بعد فك الترميز")
        val converted=convertDecodedPcmToMono16(source,decInfo.offset,decInfo.size,pcmChannels,pcmEncoding)
        val remaining=(maxPcmBytes-decodedPcmBytes).coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val keep=minOf(converted.size,remaining)
        val aligned=keep-keep%2
        if(aligned>0){
         pendingPcm=converted.copyOf(aligned)
         pendingOffset=0
         decodedPcmBytes+=aligned
        }
       }
       val eos=(decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0
       decoder!!.releaseOutputBuffer(index,false)
       if(eos || decodedPcmBytes>=maxPcmBytes)decoderOutputDone=true
       didWork=true
      }
     }
    }

    if(decoderOutputDone && pendingPcm.isEmpty() && !encoderInputDone && encoder!=null){
     val inputIndex=encoder!!.dequeueInputBuffer(0)
     if(inputIndex>=0){
      val pts=encodedPcmBytes*1_000_000L/(pcmSampleRate.toLong()*2L)
      encoder!!.queueInputBuffer(inputIndex,0,0,pts,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
      encoderInputDone=true
      didWork=true
     }
    }

    if(encoder!=null){
     val encodedIndex=encoder!!.dequeueOutputBuffer(encInfo,0)
     when{
      encodedIndex==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED->{
       if(outputTrack<0){
        outputTrack=muxer!!.addTrack(encoder!!.outputFormat)
        muxer!!.start()
        muxerStarted=true
       }
       didWork=true
      }
      encodedIndex>=0->{
       val encoded=encoder!!.getOutputBuffer(encodedIndex)
       val codecConfig=(encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG)!=0
       if(encInfo.size>0 && !codecConfig){
        require(muxerStarted && encoded!=null){"تعذر إنشاء ملف M4A"}
        encoded!!.position(encInfo.offset)
        encoded.limit(encInfo.offset+encInfo.size)
        muxer!!.writeSampleData(outputTrack,encoded,encInfo)
       }
       if((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0)encoderOutputDone=true
       encoder!!.releaseOutputBuffer(encodedIndex,false)
       didWork=true
      }
     }
    }

    if(!didWork)Thread.sleep(1)
   }
   require(encoderOutputDone && muxerStarted){"تعذر تحويل هذا الملف الصوتي. تأكد أن جهازك يدعم ترميزه أو جرّب MP3 أو M4A أو OPUS أو WAV"}
   muxer!!.stop()
   muxerStarted=false
   require(output.isFile && output.length()>0L){"تعذر إنشاء ملف الصوت الناتج"}
   Mp4AudioSanitizer.removeEditList(output)
   require(!Mp4AudioSanitizer.hasEditList(output)){"تعذر تجهيز ملف الصوت لتوافق واتساب"}
  }finally{
   runCatching{decoder?.stop()};runCatching{decoder?.release()}
   runCatching{encoder?.stop()};runCatching{encoder?.release()}
   if(muxerStarted)runCatching{muxer?.stop()}
   runCatching{muxer?.release()}
   runCatching{extractor.release()}
  }
 }

 // Decode common Android audio formats, trim to 9.5s, and encode Ogg Opus.
 private fun transcodeAndTrimToOggOpus(input:File,output:File){
  val ex=MediaExtractor();var dec:MediaCodec?=null
  try{
   ex.setDataSource(input.absolutePath);var track=-1
   for(i in 0 until ex.trackCount){val f=ex.getTrackFormat(i);if(f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true){track=i;break}}
   require(track>=0){"لم يتم التعرف على ملف الصوت"};ex.selectTrack(track)
   val fmt=ex.getTrackFormat(track);val mime=fmt.getString(MediaFormat.KEY_MIME)?:error("ترميز الصوت غير معروف")
   dec=MediaCodec.createDecoderByType(mime);dec.configure(fmt,null,null,0);dec.start()
   var rate=fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);var channels=fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);var encoding=AudioFormat.ENCODING_PCM_16BIT
   val pcm=ByteArrayOutputStream();val info=MediaCodec.BufferInfo();var inDone=false;var outDone=false;var loops=0
   val max=48_000L*2L*9_500L/1000L
   while(!outDone && loops++<100_000){
    var work=false
    if(!inDone){val ix=dec.dequeueInputBuffer(10_000);if(ix>=0){val buf=dec.getInputBuffer(ix)?:error("تعذر تجهيز الصوت");buf.clear();val time=ex.sampleTime
     if(time<0 || time>=9_500_000L){dec.queueInputBuffer(ix,0,0,9_500_000L,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inDone=true}
     else{val n=ex.readSampleData(buf,0);if(n<0){dec.queueInputBuffer(ix,0,0,0L,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inDone=true}else{dec.queueInputBuffer(ix,0,n,time,ex.sampleFlags);ex.advance()}};work=true}}
    val ix=dec.dequeueOutputBuffer(info,10_000)
    when{ix==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED->{val of=dec.outputFormat;rate=of.getInteger(MediaFormat.KEY_SAMPLE_RATE);channels=of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);encoding=runCatching{of.getInteger(MediaFormat.KEY_PCM_ENCODING)}.getOrDefault(AudioFormat.ENCODING_PCM_16BIT);work=true}
     ix>=0->{if(info.size>0 && pcm.size().toLong()<max*2){val buf=dec.getOutputBuffer(ix)?:error("تعذر قراءة الصوت");val mono=convertDecodedPcmToMono16(buf,info.offset,info.size,channels,encoding);val room=(max*2-pcm.size()).toInt().coerceAtLeast(0);pcm.write(mono,0,minOf(mono.size,room-room%2))}
      val eos=(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;dec.releaseOutputBuffer(ix,false);if(eos || pcm.size().toLong()>=max*2)outDone=true;work=true}}
    if(!work)Thread.sleep(1)
   }
   require(outDone && pcm.size()>=2){"تعذر فك ترميز هذا الصوت"}
   val bb=ByteBuffer.wrap(pcm.toByteArray()).order(java.nio.ByteOrder.LITTLE_ENDIAN);val samples=ShortArray(bb.remaining()/2){bb.short}
   writeOggOpus(resampleMonoTo48k(samples,rate),output)
  }finally{runCatching{dec?.stop()};runCatching{dec?.release()};runCatching{ex.release()}}
 }
 private fun resampleMonoTo48k(src:ShortArray,rate:Int):ShortArray{
  require(rate in 8_000..192_000){"معدل عينة الصوت غير مدعوم"};if(rate==48_000)return src
  val n=(src.size.toLong()*48_000/rate).toInt().coerceAtLeast(1)
  return ShortArray(n){i->val p=i.toDouble()*rate/48_000;val a=p.toInt().coerceIn(0,src.lastIndex);val b=(a+1).coerceAtMost(src.lastIndex);(src[a]*(1-(p-a))+src[b]*(p-a)).toInt().coerceIn(-32768,32767).toShort()}
 }
 private fun writeOggOpus(pcm:ShortArray,file:File){
  val enc=OpusEncoder(48_000,1,OpusApplication.OPUS_APPLICATION_AUDIO);enc.setBitrate(48_000)
  val serial=UUID.randomUUID().hashCode();var seq=0;var granule=0L
  BufferedOutputStream(FileOutputStream(file)).use{out->
   fun page(packet:ByteArray,gp:Long,flags:Int){
    val lace=mutableListOf<Int>();var left=packet.size;while(left>=255){lace.add(255);left-=255};lace.add(left)
    val h=ByteArray(27+lace.size);System.arraycopy("OggS".toByteArray(Charsets.US_ASCII),0,h,0,4);h[5]=flags.toByte()
    for(i in 0..7)h[6+i]=(gp ushr (8*i)).toByte();for(i in 0..3)h[14+i]=(serial ushr (8*i)).toByte();for(i in 0..3)h[18+i]=(seq ushr (8*i)).toByte()
    h[26]=lace.size.toByte();lace.forEachIndexed{j,v->h[27+j]=v.toByte()}
    val all=ByteArray(h.size+packet.size);System.arraycopy(h,0,all,0,h.size);System.arraycopy(packet,0,all,h.size,packet.size)
    val crc=oggCrc(all);for(i in 0..3)all[22+i]=(crc ushr (8*i)).toByte();out.write(all);seq++
   }
   val head=ByteArray(19);System.arraycopy("OpusHead".toByteArray(Charsets.US_ASCII),0,head,0,8);head[8]=1;head[9]=1;head[10]=0x38;head[11]=1;head[12]=0x80.toByte();head[13]=0xbb.toByte();page(head,0,2)
   val vendor="Moataseem Sticker Studio".toByteArray(Charsets.UTF_8);val tags=ByteArrayOutputStream().apply{write("OpusTags".toByteArray(Charsets.US_ASCII));write(le32(vendor.size));write(vendor);write(le32(0))}.toByteArray();page(tags,0,0)
   var off=0;while(off<pcm.size){val valid=minOf(960,pcm.size-off);val frame=ShortArray(960);System.arraycopy(pcm,off,frame,0,valid);val data=ByteArray(4000);val len=enc.encode(frame,0,960,data,0,data.size);require(len>0){"فشل ترميز OPUS"};granule+=valid;page(data.copyOf(len),312+granule,if(off+valid>=pcm.size)4 else 0);off+=valid}
  }
 }
 private fun le32(v:Int)=byteArrayOf(v.toByte(),(v ushr 8).toByte(),(v ushr 16).toByte(),(v ushr 24).toByte())
 private fun oggCrc(data:ByteArray):Int{var crc=0;for(x in data){crc=crc xor ((x.toInt() and 255) shl 24);repeat(8){crc=if(crc and 0x80000000.toInt()!=0)(crc shl 1) xor 0x04c11db7 else crc shl 1}};return crc}

 // Convert decoder output to mono signed 16-bit PCM before AAC encoding.
 private fun convertDecodedPcmToMono16(source:ByteBuffer,offset:Int,size:Int,channels:Int,encoding:Int):ByteArray{
  val bytesPerSample=when(encoding){
   AudioFormat.ENCODING_PCM_8BIT->1
   AudioFormat.ENCODING_PCM_16BIT->2
   AudioFormat.ENCODING_PCM_FLOAT,AudioFormat.ENCODING_PCM_32BIT->4
   AudioFormat.ENCODING_PCM_24BIT_PACKED->3
   else->error("ترميز PCM الناتج من جهازك غير مدعوم: $encoding")
  }
  val frameBytes=bytesPerSample*channels
  require(offset>=0 && size>=0 && offset.toLong()+size.toLong()<=source.limit().toLong()){"بيانات الصوت المفكوكة غير مكتملة"}
  val alignedSize=size-size%frameBytes
  val input=source.duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN)
  input.position(offset);input.limit(offset+alignedSize)
  val frames=alignedSize/frameBytes
  val output=ByteBuffer.allocate(frames*2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
  repeat(frames){
   var sum=0L
   repeat(channels){
    val sample=when(encoding){
     AudioFormat.ENCODING_PCM_8BIT->((input.get().toInt() and 0xff)-128) shl 8
     AudioFormat.ENCODING_PCM_16BIT->input.short.toInt()
     AudioFormat.ENCODING_PCM_FLOAT->(input.float.coerceIn(-1f,1f)*32767f).toInt()
     AudioFormat.ENCODING_PCM_24BIT_PACKED->{
      val b0=input.get().toInt() and 0xff
      val b1=input.get().toInt() and 0xff
      val b2=input.get().toInt()
      (b0 or (b1 shl 8) or (b2 shl 16)) shr 8
     }
     AudioFormat.ENCODING_PCM_32BIT->input.int shr 16
     else->0
    }
    sum+=sample.toLong()
   }
   output.putShort((sum/channels).coerceIn(-32768L,32767L).toShort())
  }
  return output.array()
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
    val duration=if(name.endsWith(".opus")){
     oggOpusDurationMs(sound)
    }else{
     val retriever=MediaMetadataRetriever()
     try{
      retriever.setDataSource(sound.absolutePath)
      retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?:0L
     }finally{runCatching{retriever.release()}}
    }
    require(duration in 1..10_000L){"صوت الملصق المحدد يجب ألا يتجاوز 10 ثوانٍ"}
    ProviderDiagnostics.log(c,"SOUND_VALIDATION_OK file=$name bytes=${sound.length()} durationMs=$duration")
   }
  }
 }

 private fun isOggOpusFile(file:File):Boolean{
  if(!file.isFile || file.length()<47L)return false
  val header=ByteArray(47)
  file.inputStream().use{input->
   var offset=0
   while(offset<header.size){
    val count=input.read(header,offset,header.size-offset)
    if(count<=0)return false
    offset+=count
   }
  }
  return String(header,0,4,Charsets.US_ASCII)=="OggS" &&
   String(header,28,8,Charsets.US_ASCII)=="OpusHead"
 }

 // Match WhatsApp's Opus duration calculation: final Ogg granule position minus Opus pre-skip at 48 kHz.
 private fun oggOpusDurationMs(file:File):Long{
  val bytes=file.readBytes()
  require(bytes.size>=47 && String(bytes,0,4,Charsets.US_ASCII)=="OggS" &&
   String(bytes,28,8,Charsets.US_ASCII)=="OpusHead"){
   "ملف OPUS ليس صوت Opus داخل حاوية Ogg صالحة"
  }
  val preSkip=(bytes[38].toInt() and 0xff) or ((bytes[39].toInt() and 0xff) shl 8)
  for(i in bytes.size-27 downTo 0){
   if(bytes[i]=='O'.code.toByte() && bytes[i+1]=='g'.code.toByte() &&
    bytes[i+2]=='g'.code.toByte() && bytes[i+3]=='S'.code.toByte()){
    var granule=0L
    for(b in 7 downTo 0){
     granule=(granule shl 8) or (bytes[i+6+b].toLong() and 0xffL)
    }
    require(granule>preSkip.toLong()){ "تعذر قراءة مدة ملف OPUS من بيانات Ogg" }
    return (granule-preSkip.toLong())*1000L/48_000L
   }
  }
  error("ملف OPUS لا يحتوي على صفحة Ogg نهائية صالحة")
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