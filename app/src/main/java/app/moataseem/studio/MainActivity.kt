package app.moataseem.studio

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.*

class MainActivity:Activity(){
 private lateinit var list:LinearLayout
 private lateinit var packName:EditText
 private lateinit var publisher:EditText
 private lateinit var animated:CheckBox
 private var selected:String?=null
 private val purple=Color.rgb(119,70,194);private val bg=Color.rgb(9,7,20);private val card=Color.rgb(27,21,45)
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);window.statusBarColor=bg;window.navigationBarColor=bg;draw()}
 private fun draw(){
  val scroll=ScrollView(this);val body=LinearLayout(this).apply{orientation=1;setPadding(dp(18),dp(18),dp(18),dp(24));setBackgroundColor(bg)};scroll.addView(body);setContentView(scroll)
  val hero=LinearLayout(this).apply{orientation=1;gravity=Gravity.CENTER;background=round(card,22);setPadding(dp(16),dp(18),dp(16),dp(18))}
  hero.addView(ImageView(this).apply{setImageResource(R.drawable.ic_launcher)},LinearLayout.LayoutParams(dp(96),dp(96)))
  hero.addView(text("𝑴𝑶𝑨𝑻𝑨𝑺𝑬𝑬𝑴",26,Color.WHITE,true));hero.addView(text("ULTIMATE STICKER STUDIO",11,0xffc5a4ff.toInt(),true));hero.addView(text("اصنع حزم ملصقاتك الصوتية والمتحركة والعادية",13,0xffc4bdd3.toInt()))
  body.addView(hero,match())
  body.addView(text("إنشاء حزمة جديدة",18,Color.WHITE,true).apply{setPadding(0,dp(22),0,dp(8))})
  packName=edit("اسم الحزمة");publisher=edit("اسم الناشر / المصمم");animated=CheckBox(this).apply{text="حزمة متحركة (Animated WebP)";setTextColor(Color.WHITE);buttonTintList=android.content.res.ColorStateList.valueOf(0xffb78cff.toInt())}
  body.addView(packName,match());body.addView(publisher,match());body.addView(animated)
  body.addView(button("＋ إنشاء الحزمة",true){val n=packName.text.toString().trim();val p=publisher.text.toString().trim();if(n.isBlank()||p.isBlank())toast("اكتب اسم الحزمة والناشر")else{selected=PackStore.create(this,n,p,animated.isChecked).id;packName.text.clear();publisher.text.clear();animated.isChecked=false;toast("تم إنشاء الحزمة! أضف 3 ملصقات على الأقل.");refresh()}})
  body.addView(text("حزمك",18,Color.WHITE,true).apply{setPadding(0,dp(24),0,dp(8))})
  list=LinearLayout(this).apply{orientation=1};body.addView(list,match());refresh()
  body.addView(text("الملصق العادي: صورة تتحول تلقائيًا إلى WebP ‏512×512. المتحرك: استورد Animated WebP. أضف صوت OPUS أو M4A لكل ملصق.",12,0xffb8afca.toInt()).apply{setPadding(dp(3),dp(18),dp(3),0)})
 }
 private fun refresh(){
  if(!::list.isInitialized)return;list.removeAllViews();val packs=PackStore.all(this)
  if(packs.isEmpty())list.addView(text("لا توجد حزم بعد — أنشئ أول حزمة بالأعلى ✨",14,0xffb8afca.toInt()))
  packs.forEach{p->
   val box=LinearLayout(this).apply{orientation=1;background=round(card,18);setPadding(dp(14),dp(14),dp(14),dp(14))}
   box.addView(text(p.name,17,Color.WHITE,true));box.addView(text(p.publisher+" • "+p.stickers.size+"/30 ملصق",12,0xffb8afca.toInt()))
   box.addView(text(if(p.stickers.size>=3)"جاهزة للإضافة" else "تحتاج "+(3-p.stickers.size)+" ملصقات إضافية",12,0xffbba0ff.toInt()).apply{setPadding(0,dp(8),0,dp(4))})
   box.addView(button("＋ إضافة ملصقات متعددة دفعة واحدة",false){selected=p.id;picker(101,"image/*",true)})
   box.addView(button("🖼 اختيار صورة غلاف الحزمة",false){selected=p.id;picker(103,"image/*")})
   box.addView(button("♫ إضافة صوت لآخر ملصق",false){if(p.stickers.isEmpty())toast("أضف ملصقًا أولًا")else{selected=p.id;picker(102,"audio/*")}})
   box.addView(button("إضافة الحزمة إلى واتساب  →",true){if(p.stickers.size<3)toast("أضف 3 ملصقات على الأقل")else try{startActivityForResult(Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK").putExtra("sticker_pack_id",p.id).putExtra("sticker_pack_authority",BuildConfig.CONTENT_PROVIDER_AUTHORITY).putExtra("sticker_pack_name",p.name),200)}catch(e:Exception){toast("تأكد من تثبيت واتساب وتحديثه")}})
   list.addView(box,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(12)})
  }
 }
 private fun picker(code:Int,type:String,multiple:Boolean=false){
  val i=Intent(Intent.ACTION_OPEN_DOCUMENT).setType(type).addCategory(Intent.CATEGORY_OPENABLE)
  if(multiple)i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true)
  startActivityForResult(i,code)
 }
 @Deprecated("legacy picker")
 override fun onActivityResult(req:Int,res:Int,data:Intent?){
  super.onActivityResult(req,res,data);if(res!=RESULT_OK||data==null)return
  val id=selected?:return
  try{
   when(req){
    101->{
     val uris=mutableListOf<Uri>()
     data.clipData?.let{clip->for(i in 0 until clip.itemCount)uris.add(clip.getItemAt(i).uri)}
     if(uris.isEmpty())data.data?.let{uris.add(it)}
     if(uris.isEmpty())error("لم يتم اختيار صور")
     var added=0;val errors=mutableListOf<String>()
     for(uri in uris){try{PackStore.add(this,id,uri);added++}catch(e:Exception){errors.add(e.message?: "تعذر استيراد صورة")}}
     toast("تمت إضافة "+added+" من "+uris.size+" ملصق"+if(errors.isNotEmpty())" • تعذر إضافة "+errors.size else "")
    }
    102->{val uri=data.data?:error("لم يتم اختيار صوت");PackStore.sound(this,id,uri);toast("تم إرفاق الصوت بآخر ملصق 🔊")}
    103->{val uri=data.data?:error("لم يتم اختيار صورة");PackStore.setCover(this,id,uri);toast("تم تحديث صورة غلاف الحزمة 🖼")}
   }
  }catch(e:Exception){toast(e.message?: "تعذر استيراد الملف")}
  refresh()
 }
 private fun text(s:String,size:Int,color:Int,bold:Boolean=false)=TextView(this).apply{text=s;textSize=size.toFloat();setTextColor(color);if(bold)typeface=Typeface.DEFAULT_BOLD;textAlignment=TextView.TEXT_ALIGNMENT_CENTER}
 private fun edit(h:String)=EditText(this).apply{hint=h;setHintTextColor(0xffaaa0bd.toInt());setTextColor(Color.WHITE);textSize=14f;singleLine=true;setPadding(dp(13),0,dp(13),0);background=round(0xff241c3a.toInt(),12);layoutParams=LinearLayout.LayoutParams(-1,dp(50)).apply{bottomMargin=dp(8)}}
 private fun button(s:String,primary:Boolean,click:()->Unit)=Button(this).apply{text=s;textSize=13f;isAllCaps=false;setTextColor(Color.WHITE);background=round(if(primary)purple else 0xff40315e.toInt(),12);setOnClickListener{click()};layoutParams=LinearLayout.LayoutParams(-1,dp(46)).apply{topMargin=dp(5)}}
 private fun round(c:Int,r:Int)=GradientDrawable().apply{setColor(c);cornerRadius=dp(r).toFloat()}
 private fun match()=LinearLayout.LayoutParams(-1,-2)
 private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
 private fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
}