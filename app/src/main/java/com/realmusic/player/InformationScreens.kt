package com.realmusic.player

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal data class InstalledMusicVersion(val name:String,val code:Long)

internal fun installedMusicVersion(context:Context):InstalledMusicVersion {
    return runCatching {
        @Suppress("DEPRECATION")
        val info=context.packageManager.getPackageInfo(context.packageName,0)
        @Suppress("DEPRECATION")
        val code=if(Build.VERSION.SDK_INT>=28)info.longVersionCode else info.versionCode.toLong()
        InstalledMusicVersion(info.versionName.orEmpty(),code)
    }.getOrDefault(InstalledMusicVersion("—",0L))
}

private fun storeUrl(packageName:String)="https://play.google.com/store/apps/details?id="+packageName

internal fun openMusicPlayStore(context:Context,packageName:String) {
    val market=Intent(Intent.ACTION_VIEW,Uri.parse("market://details?id="+packageName)).setPackage("com.android.vending")
    if(runCatching{context.startActivity(market)}.isFailure)openMusicLink(context,storeUrl(packageName))
}

private fun openMusicLink(context:Context,url:String) {
    if(runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}.isFailure)
        Toast.makeText(context,"Unable to open link",Toast.LENGTH_SHORT).show()
}

internal fun shareMusicApp(context:Context) {
    val send=Intent(Intent.ACTION_SEND).apply {
        type="text/plain"
        putExtra(Intent.EXTRA_SUBJECT,"Real Music Player")
        putExtra(Intent.EXTRA_TEXT,"Real Music Player\n"+storeUrl(context.packageName))
    }
    runCatching{context.startActivity(Intent.createChooser(send,null))}
}

private data class PublishedApp(
    val ar:String,val en:String,val arDesc:String,val enDesc:String,
    val packageName:String,val iconUrl:String,val fallback:ImageVector
)

// Official Google Play developer catalog (5806307670414876238).
// Icons are the official Google Play images, loaded on demand and cached locally.
private val publishedApps=listOf(
    PublishedApp("محراب - أعلام التلاوة","Mihrab","القرآن والتلاوات والأذان والأذكار","Quran, recitations and daily worship",
        "com.khairy.mihrab","https://play-lh.googleusercontent.com/pcsb/AEecphZBIXB6RlClDyQn7MxKRTSX4wYZTkNMGkssTazXq6G45r_j3xlgzHp4K64Y_Y51gklEiPg_1910UEJe5YQ7AuEUP8ilhd4=w240-h480",Icons.Default.MenuBook),
    PublishedApp("My Links","My Links","حفظ الروابط وتنظيمها","Bookmark manager",
        "com.khairy.mylinks","https://play-lh.googleusercontent.com/NJQ-O0l8WUtP1Gt9IxLmx3d59DYCB5SZIhP7sW9rMguvDAbZg0wnGYiewjoIAxtgVFx6s8bvw7u8Pnh2QyS8_KA=w240-h480",Icons.Default.Bookmark),
    PublishedApp("دليل طنبدي","Tanbadi Guide","دليل الخدمات والأنشطة المحلية","Local services directory",
        "com.aistudio.tanbadidirectory.wbqzj","https://play-lh.googleusercontent.com/0iFBfmKBBJDIJe1CDsaSWkSPY9YyNyCrYN_ZtPE_UDyIrlPpbl1h2htjVA6em_LIX5lFy0y4H_ume6-xx1ub4Ls=w240-h480",Icons.Default.Place),
    PublishedApp("رفيق المسلم","Muslim Companion","القرآن والأذكار ومواقيت الصلاة","Quran, remembrance and prayer times",
        "com.app.rafiqalmuslim","https://play-lh.googleusercontent.com/_CvcjwLibkhwpq-yaQiPxwNyO_Yldc5MAypdq50y7ZncNt4onTqmLpSKvADywr-ajV4X0aNCBdYX3Wyny07MPg=w240-h480",Icons.Default.MenuBook),
    PublishedApp("هل تستطيع النجاة؟","Can You Survive?","لعبة مغامرات وقرارات تفاعلية","Interactive survival adventure",
        "com.app.canyousurvivemobile","https://play-lh.googleusercontent.com/L8NDpOKLv7pNSCKGo6WDHPPGHT16CO8Kst77Kz4LQbVW6N1scMOduK59UK9-AF5_cGfzx435AqQ-LuTOb1TSCGE=w240-h480",Icons.Default.SportsEsports)
)

private val infoBerry=Color(0xFFAD2452)
private val infoSky=Color(0xFF159AC5)
private fun infoInk(dark:Boolean)=if(dark)Color(0xFFFFF4F8)else Color(0xFF24313A)

@Composable
internal fun MusicInformationPage(page:String,ar:Boolean,dark:Boolean,modifier:Modifier=Modifier) {
    val context=LocalContext.current
    val version=remember(context){installedMusicVersion(context)}
    fun t(a:String,b:String)=if(ar)a else b
    val ink=infoInk(dark)
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(13.dp)) {
        when(page) {
            "about"->{
                InformationHero(t("مشغل موسيقى بطابع كلاسيكي","A classic-inspired music player"),dark,version.name)
                InfoCard(t("لمحة عن التطبيق","About the app"),Icons.Default.Info,dark) {
                    Body(t("Real Music Player مشغل موسيقى محلي بتصميم مستوحى من الكاسيت الكلاسيكي، يجمع بين تجربة الاستماع الحديثة واللمسات ثلاثية الأبعاد. استمتع بمكتبتك الصوتية دون الحاجة إلى اتصال بالإنترنت.",
                        "Real Music Player combines a classic cassette-inspired design with modern local music playback. Enjoy your own audio library without an internet connection."),dark)
                }
                InfoCard(t("بيانات التطبيق","App details"),Icons.Default.Apps,dark) {
                    InfoValue(t("اسم التطبيق","App name"),"Real Music Player",dark)
                    InfoValue(t("الإصدار","Version"),version.name,dark)
                    InfoValue(t("رقم البناء","Build number"),version.code.toString(),dark)
                    InfoValue(t("معرّف التطبيق","Package"),context.packageName,dark)
                    InfoValue(t("المطور","Developer"),"Khairy Eid Aly",dark)
                    InfoValue(t("النظام","Platform"),"Android",dark)
                }
                InfoCard(t("أبرز المميزات","Features"),Icons.Default.GraphicEq,dark) {
                    listOf(t("تشغيل ملفات الموسيقى المحلية في الخلفية","Local music and background playback"),
                        t("كاسيت ثلاثي الأبعاد وموجات صوتية حية","3D cassette and live audio visualizer"),
                        t("تنظيم الأغاني والفنانين والألبومات والمجلدات","Songs, artists, albums and folders"),
                        t("قوائم التشغيل والمفضلة ومؤقت النوم","Playlists, favorites and sleep timer"),
                        t("واجهة عربية وإنجليزية ووضع داكن","Arabic and English, with dark mode")).forEach {
                        Row(Modifier.fillMaxWidth().padding(vertical=5.dp),verticalAlignment=Alignment.CenterVertically) {
                            Icon(Icons.Default.CheckCircle,null,tint=infoSky,modifier=Modifier.size(19.dp))
                            Spacer(Modifier.width(8.dp));Text(it,color=ink,fontSize=14.sp)
                        }
                    }
                }
            }
            "privacy"->{
                InfoCard(t("خصوصيتك أولاً","Your privacy comes first"),Icons.Default.PrivacyTip,dark) {
                    Body(t("Real Music Player لا يتطلب إنشاء حساب. يتم تشغيل الموسيقى الموجودة على جهازك محليًا، دون رفع ملفاتك الصوتية إلى خوادم المطور.", "Real Music Player requires no account. Audio files on your device are played locally and are not uploaded to the developer's servers."),dark)
                }
                InfoCard(t("الأذونات والبيانات المحلية","Permissions and local data"),Icons.Default.Folder,dark) {
                    Body(t("يطلب التطبيق إذن الوصول إلى الصوتيات (أو مساحة التخزين في إصدارات Android القديمة) لعرض الملفات وتشغيلها. تُستخدم خدمة تشغيل الوسائط لمواصلة الاستماع في الخلفية. لا يستخدم التطبيق الميكروفون أو الموقع أو جهات الاتصال.", "Audio or legacy storage access is used to list and play files. A media playback foreground service supports background listening. The app does not use your microphone, location or contacts."),dark)
                    Body(t("يُطلب إذن تعديل إعدادات النظام فقط عند اختيار ضبط نغمة الرنين. مشاركة ملف صوتي تتم عبر تطبيق تختاره أنت، ولا يرفع المطور الملف إلى خوادمه.","System settings permission is requested only when you choose to set a ringtone. Audio sharing uses an app you select; the developer does not upload your file."),dark)
                    Body(t("تُحفظ المفضلة وقوائم التشغيل والإعدادات على جهازك. قد تشملها النسخ الاحتياطية لنظام Android وفق إعدادات جهازك. يمكنك مسح بيانات التطبيق من إعدادات الهاتف.", "Favorites, playlists and preferences are stored on your device. Android system backup may include them according to your device settings. You can clear app data in Android settings."),dark)
                }
                InfoCard(t("الاتصال بالإنترنت","Network access"),Icons.Default.Language,dark) {
                    Body(t("لا يحتاج تشغيل الموسيقى المحلية إلى الإنترنت. عند فتح صفحة المطور، قد يجلب التطبيق أيقونات التطبيقات العامة من خوادم Google Play ويخزنها مؤقتًا. لا يرسل أسماء أغانيك أو ملفاتك أو قوائم التشغيل ضمن هذا الطلب. قد تطبق Google سياسة الخصوصية الخاصة بها على اتصال الشبكة.", "Local playback works offline. Opening the developer page may retrieve public app icons from Google Play and cache them. Music files, song names and playlists are not included in these requests. Google's own privacy practices apply to that network connection."),dark)
                    Body(t("قد تفتح أزرار التقييم والمشاركة والروابط تطبيقات أو مواقع خارجية باختيارك. لا يتضمن هذا الإصدار نظام إعلانات أو تحليلات من المطور.", "Rating, sharing and external links may open other apps or websites at your request. This version contains no developer advertising or analytics SDK."),dark)
                }
                InfoCard(t("التواصل بشأن الخصوصية","Privacy contact"),Icons.Default.Email,dark) {
                    InfoLink(Icons.Default.Email,"khairy.eldelar50@gmail.com",dark){openMusicLink(context,"mailto:khairy.eldelar50@gmail.com")}
                }
            }
            "disclaimer"->{
                InfoCard(t("طبيعة التطبيق","Nature of the app"),Icons.Default.Gavel,dark) {
                    Body(t("Real Music Player أداة لتشغيل وإدارة الملفات الصوتية الموجودة على جهاز المستخدم. لا يوفر مكتبة أغاني للتنزيل ولا يبيع أو يستضيف محتوى موسيقيًا.", "Real Music Player is a tool for playing and organizing audio files on the user's device. It does not supply a downloadable music catalog, sell music or host tracks."),dark)
                }
                InfoCard(t("حقوق الملكية الفكرية","Intellectual property"),Icons.Default.Copyright,dark) {
                    Body(t("تظل حقوق الأغاني والألبومات والصور والعلامات التجارية لأصحابها. يُرجى استخدام الملفات التي تملك حق الوصول إليها واحترام حقوق أصحاب المحتوى والقوانين المعمول بها.", "Songs, albums, artwork and trademarks remain the property of their respective owners. Please use audio you are authorized to access and respect applicable rights and laws."),dark)
                }
                InfoCard(t("الاستخدام والتوافق","Use and compatibility"),Icons.Default.Shield,dark) {
                    Body(t("قد يختلف دعم الملفات وميزات التشغيل حسب صيغة الملف وإصدار Android والجهاز. لا يضمن التطبيق إمكانية تشغيل جميع الملفات. يرجى الاحتفاظ بنسخة من ملفاتك المهمة والاستماع بمستوى صوت آمن.", "File compatibility and playback features may vary by format, Android version and device. Not every file is guaranteed to play. Keep backups of important files and listen at safe volume levels."),dark)
                }
            }
            "developer"->{
                val shape=RoundedCornerShape(24.dp)
                Column(Modifier.fillMaxWidth().shadow(5.dp,shape).clip(shape)
                    .background(Brush.verticalGradient(if(dark)listOf(Color(0xFF315A70),Color(0xFF243746))else listOf(Color(0xFFC4F2FF),Color(0xFFEDF9FC),Color(0xFFFFF5E9))))
                    .border(1.dp,Color.White.copy(alpha=.8f),shape).padding(20.dp),
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    Box(Modifier.size(92.dp).shadow(4.dp,CircleShape).clip(CircleShape).background(infoSky).border(2.dp,Color.White,CircleShape),contentAlignment=Alignment.Center) {
                        Image(painterResource(R.drawable.developer_photo),"Khairy Eid Aly",Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("خيري عيد علي",fontSize=24.sp,fontWeight=FontWeight.ExtraBold,color=ink)
                    Text("Khairy Eid Aly • Khairy Eldelar",fontSize=13.sp,fontWeight=FontWeight.SemiBold,color=ink.copy(alpha=.78f))
                    Text(t("مطوّر تطبيقات أندرويد وصانع محتوى تقني","Android developer & technology content creator"),color=ink,fontSize=14.sp,textAlign=TextAlign.Center,modifier=Modifier.padding(top=9.dp))
                    Body(t("أهتم بتطوير تطبيقات عربية سهلة الاستخدام تجمع بين الفائدة والتصميم المميز، وتقديم محتوى تقني مبسط يساعد المستخدمين في حياتهم اليومية.", "I develop easy-to-use Arabic apps that combine useful features with distinctive design, and create accessible technology content for everyday users."),dark)
                }
                InfoCard(t("تواصل مع المطور","Contact the developer"),Icons.Default.Email,dark) {
                    InfoLink(Icons.Default.Email,"khairy.eldelar50@gmail.com",dark){openMusicLink(context,"mailto:khairy.eldelar50@gmail.com")}
                    InfoLink(Icons.Default.Language,t("المدونة الرسمية","Official blog"),dark){openMusicLink(context,"https://khairyeid.blogspot.com/")}
                    InfoLink(Icons.Default.Public,t("الموقع الشخصي","Official website"),dark){openMusicLink(context,"https://khairyeldelar.github.io/Khairyeldelar/")}
                    InfoLink(Icons.Default.PlayCircleOutline,"YouTube",dark){openMusicLink(context,"https://www.youtube.com/@khairyeldelar")}
                    InfoLink(Icons.Default.CameraAlt,"Instagram",dark){openMusicLink(context,"https://www.instagram.com/khairy.eldelar")}
                    InfoLink(Icons.Default.People,"Facebook",dark){openMusicLink(context,"https://www.facebook.com/khairy.eldelar")}
                    InfoLink(Icons.Default.Shop,t("صفحة المطور على Google Play","Google Play developer profile"),dark){openMusicLink(context,"https://play.google.com/store/apps/dev?id=5806307670414876238")}
                }
                InfoCard(t("تطبيقاتي على Google Play","My apps on Google Play"),Icons.Default.Apps,dark) {
                    publishedApps.forEachIndexed { i,app ->
                        PublishedAppRow(app,ar,dark){openMusicPlayStore(context,app.packageName)}
                        if(i!=publishedApps.lastIndex)HorizontalDivider(color=ink.copy(alpha=.09f))
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun InformationHero(subtitle:String,dark:Boolean,version:String) {
    val shape=RoundedCornerShape(24.dp)
    Column(Modifier.fillMaxWidth().shadow(4.dp,shape).clip(shape)
        .background(Brush.verticalGradient(if(dark)listOf(Color(0xFF315A70),Color(0xFF243746))else listOf(Color(0xFFD5F6FF),Color(0xFF8ED9ED),Color(0xFFFFF2DE))))
        .border(1.dp,Color.White.copy(alpha=.8f),shape).padding(18.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Image(painterResource(R.drawable.app_icon),"Real Music Player",Modifier.size(82.dp).clip(RoundedCornerShape(20.dp)))
        Spacer(Modifier.height(9.dp))
        Text("Real Music Player",fontSize=22.sp,fontWeight=FontWeight.ExtraBold,color=infoInk(dark))
        Text(subtitle,fontSize=13.sp,color=infoInk(dark),textAlign=TextAlign.Center)
        Text("v"+version,fontSize=12.sp,fontWeight=FontWeight.Bold,color=Color.White,
            modifier=Modifier.padding(top=9.dp).background(infoBerry,RoundedCornerShape(18.dp)).padding(horizontal=14.dp,vertical=5.dp))
    }
}

@Composable
private fun InfoCard(title:String,icon:ImageVector,dark:Boolean,content:@Composable ColumnScope.()->Unit) {
    val shape=RoundedCornerShape(21.dp)
    Column(Modifier.fillMaxWidth().shadow(3.dp,shape).clip(shape)
        .background(if(dark)Color(0xFF342831)else Color(0xFFFFF9F2))
        .border(1.dp,Color.White.copy(alpha=if(dark).13f else .9f),shape)) {
        Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(if(dark)listOf(Color(0xFF39647D),Color(0xFF4E344E))else listOf(Color(0xFFC9F1FC),Color(0xFFFFE7ED))))
            .padding(horizontal=14.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
            Icon(icon,null,tint=if(dark)Color.White else infoBerry,modifier=Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text(title,fontWeight=FontWeight.ExtraBold,color=infoInk(dark),fontSize=16.sp)
        }
        Column(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(3.dp),content=content)
    }
}

@Composable
private fun Body(text:String,dark:Boolean) {
    Text(text,color=infoInk(dark),fontSize=14.sp,lineHeight=23.sp,modifier=Modifier.padding(vertical=4.dp))
}

@Composable
private fun InfoValue(label:String,value:String,dark:Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical=7.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(label,color=infoInk(dark).copy(alpha=.75f),fontSize=13.sp,modifier=Modifier.weight(.42f))
        Text(value,color=infoInk(dark),fontSize=13.sp,fontWeight=FontWeight.Bold,
            textAlign=TextAlign.End,modifier=Modifier.weight(.58f),maxLines=2,overflow=TextOverflow.Ellipsis)
    }
}

@Composable
private fun InfoLink(icon:ImageVector,label:String,dark:Boolean,onClick:()->Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).clickable(onClick=onClick)
        .padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
        Icon(icon,null,tint=infoSky,modifier=Modifier.size(22.dp))
        Spacer(Modifier.width(9.dp))
        Text(label,color=infoInk(dark),fontSize=13.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f))
        Icon(Icons.Default.OpenInNew,null,tint=infoBerry,modifier=Modifier.size(18.dp))
    }
}

@Composable
private fun PublishedAppRow(app:PublishedApp,ar:Boolean,dark:Boolean,onClick:()->Unit) {
    val context=LocalContext.current
    val bitmap by produceState<Bitmap?>(null,app.packageName) {
        value=withContext(Dispatchers.IO){loadPublishedIcon(context,app)}
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick=onClick).padding(vertical=9.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).shadow(2.dp,RoundedCornerShape(13.dp)).clip(RoundedCornerShape(13.dp))
            .background(Color(0xFFD9F3FA)),contentAlignment=Alignment.Center) {
            val image=bitmap
            if(image!=null)Image(image.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
            else Icon(app.fallback,null,tint=infoSky,modifier=Modifier.size(30.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal=10.dp)) {
            Text(if(ar)app.ar else app.en,fontSize=14.sp,fontWeight=FontWeight.Bold,color=infoInk(dark),maxLines=2,overflow=TextOverflow.Ellipsis)
            Text(if(ar)app.arDesc else app.enDesc,fontSize=11.sp,color=infoInk(dark).copy(alpha=.7f),maxLines=2,overflow=TextOverflow.Ellipsis)
            Text("Google Play",fontSize=11.sp,color=if(dark)Color(0xFF91E3FF)else infoSky,fontWeight=FontWeight.SemiBold)
        }
        Icon(Icons.Default.OpenInNew,null,tint=infoBerry,modifier=Modifier.size(19.dp))
    }
}

private fun loadPublishedIcon(context:Context,app:PublishedApp):Bitmap? {
    val cache=File(context.cacheDir,"published-app-icons")
    val file=File(cache,app.packageName+".png")
    if(file.isFile)BitmapFactory.decodeFile(file.absolutePath)?.let{return it}
    return runCatching {
        val connection=URL(app.iconUrl).openConnection() as HttpsURLConnection
        connection.connectTimeout=5000
        connection.readTimeout=5000
        try {
            if(connection.responseCode !in 200..299)return@runCatching null
            val bitmap=connection.inputStream.use{BitmapFactory.decodeStream(it)}
            if(bitmap!=null)runCatching {
                cache.mkdirs()
                file.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            }
            bitmap
        }finally{connection.disconnect()}
    }.getOrNull()
}
