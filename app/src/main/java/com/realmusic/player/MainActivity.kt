package com.realmusic.player

import android.Manifest
import android.os.Bundle
import android.os.Build
import android.content.ComponentName
import android.content.ContentUris
import android.provider.MediaStore
import android.media.audiofx.Visualizer
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.*
import androidx.media3.session.*
import kotlinx.coroutines.delay
import kotlin.math.*
import org.json.JSONObject
import org.json.JSONArray

data class Song(val id: Long,val title:String,val artist:String,val album:String,val folder:String,val duration:Long) {
 fun item()=MediaItem.Builder().setMediaId(id.toString()).setUri(ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,id)).setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album).build()).build()
}
class MainActivity: ComponentActivity() {
 private var songs by mutableStateOf(listOf<Song>())
 private var controller by mutableStateOf<MediaController?>(null)
 private val permission=registerForActivityResult(ActivityResultContracts.RequestPermission()){ if(it) scan() }
 private val audioPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()){}
 private lateinit var future: com.google.common.util.concurrent.ListenableFuture<MediaController>
 override fun onCreate(savedInstanceState:Bundle?) { super.onCreate(savedInstanceState)
  future=MediaController.Builder(this,SessionToken(this,ComponentName(this,PlaybackService::class.java))).buildAsync()
  future.addListener({runCatching{controller=future.get()}},mainExecutor)
  setContent { MusicApp(songs,controller,{requestLibrary()},{audioPermission.launch(Manifest.permission.RECORD_AUDIO)}) }
  requestLibrary()
 }
 private fun requestLibrary(){val p=if(Build.VERSION.SDK_INT>=33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE; if(checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED) scan() else permission.launch(p)}
 private fun scan(){ val result=mutableListOf<Song>(); val columns=arrayOf("_id","title","artist","album","_data","duration"); runCatching { contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,columns,"duration > 0",null,"title ASC")?.use { c->while(c.moveToNext()) result.add(Song(c.getLong(0),c.getString(1)?:"Unknown",c.getString(2)?:"Unknown",c.getString(3)?:"Unknown",c.getString(4)?.substringBeforeLast('/')?.substringAfterLast('/')?:"Music",c.getLong(5))) } }; songs=result }
 override fun onDestroy(){MediaController.releaseFuture(future);super.onDestroy()}
}
private val accents=listOf(Color(0xFF00CFFF),Color(0xFFB65CFF),Color(0xFFFFB340),Color(0xFFFF4F93))
private fun time(ms:Long)="%d:%02d".format(ms.coerceAtLeast(0)/60000,ms.coerceAtLeast(0)/1000%60)
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun MusicApp(songs:List<Song>,player:MediaController?,scan:()->Unit,grantAudio:()->Unit){
 val ctx=LocalContext.current; val prefs=remember{ctx.getSharedPreferences("music",0)}
 var dark by remember{mutableStateOf(prefs.getBoolean("dark",true))}; var arabic by remember{mutableStateOf(prefs.getBoolean("ar",true))}
 fun tr(a:String,b:String)=if(arabic)a else b
 var style by remember{mutableIntStateOf(prefs.getInt("style",0))}; var wave by remember{mutableIntStateOf(prefs.getInt("wave",0))}
 var page by remember{mutableStateOf("home")}; var query by remember{mutableStateOf("")}; var group by remember{mutableStateOf("")}; var groupType by remember{mutableStateOf("")}
 var fav by remember{mutableStateOf(prefs.getStringSet("fav",emptySet())!!.toSet())}
 var lists by remember{mutableStateOf(runCatching{val j=JSONObject(prefs.getString("lists","{}")!!);j.keys().asSequence().associateWith{k->val a=j.getJSONArray(k);(0 until a.length()).map{a.getString(it)} }}.getOrDefault(emptyMap()))}
 fun saveLists(){val j=JSONObject();lists.forEach{(k,v)->j.put(k,JSONArray(v))};prefs.edit().putString("lists",j.toString()).apply()}
 var current by remember{mutableStateOf<Song?>(null)}; var playing by remember{mutableStateOf(false)}; var pos by remember{mutableLongStateOf(0)}; var duration by remember{mutableLongStateOf(0)}; var queue by remember{mutableStateOf(listOf<Song>())}; var sleep by remember{mutableLongStateOf(0)}
 var dialog by remember{mutableStateOf("")}; var name by remember{mutableStateOf("")}; var selected by remember{mutableStateOf<Song?>(null)}
 var samples by remember{mutableStateOf(ByteArray(0))}; var visual by remember{mutableStateOf(false)}
 DisposableEffect(visual,playing){var v:Visualizer?=null;if(visual&&playing){runCatching{v=Visualizer(0);v!!.captureSize=Visualizer.getCaptureSizeRange()[0];v!!.setDataCaptureListener(object:Visualizer.OnDataCaptureListener{override fun onWaveFormDataCapture(x:Visualizer?,data:ByteArray?,rate:Int){if(data!=null)samples=data.copyOf()};override fun onFftDataCapture(x:Visualizer?,data:ByteArray?,rate:Int){}},Visualizer.getMaxCaptureRate()/2,true,false);v!!.enabled=true}};onDispose{runCatching{v?.release()};samples=ByteArray(0)}}
 LaunchedEffect(player,songs){while(true){if(player!=null){current=songs.find{it.id.toString()==player.currentMediaItem?.mediaId};playing=player.isPlaying;pos=player.currentPosition;duration=player.duration.coerceAtLeast(0);queue=(0 until player.mediaItemCount).mapNotNull{i->songs.find{it.id.toString()==player.getMediaItemAt(i).mediaId}};if(sleep>0&&System.currentTimeMillis()>=sleep){player.pause();sleep=0}};delay(250)}}
 fun play(s:Song,items:List<Song>){player?.apply{setMediaItems(items.map{it.item()},items.indexOf(s).coerceAtLeast(0),0);prepare();play()};page="player"}
 fun favorite(s:Song){val id=s.id.toString();fav=if(id in fav)fav-id else fav+id;prefs.edit().putStringSet("fav",fav).apply()}
 val accent=accents[style];val bg=if(dark)Color(0xFF080D1D) else Color(0xFFF4F3FA);val fg=if(dark)Color.White else Color(0xFF17182D)
 MaterialTheme(colorScheme=if(dark)darkColorScheme(primary=accent,background=bg,surface=Color(0xFF151C30))else lightColorScheme(primary=accent,background=bg,surface=Color.White)){
 Scaffold(containerColor=bg,topBar={TopAppBar(title={Text(if(page=="home")"Real Music Player" else when(page){"player"->tr("المشغل","Now playing");"settings"->tr("الإعدادات","Settings");"favorites"->tr("المفضلة","Favorites");"search"->tr("بحث","Search");"queue"->tr("قائمة الانتظار","Queue");else->tr("مكتبتي","Library")},fontWeight=FontWeight.Bold)},navigationIcon={if(page!="home")TextButton(onClick={page="home"}){Text("‹",fontSize=28.sp)}},actions={TextButton(onClick={page="search"}){Text("⌕",fontSize=25.sp)}})},bottomBar={Column{if(current!=null&&page!="player"){Surface(onClick={page="player"},color=MaterialTheme.colorScheme.surface){Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically){Text("♫",color=accent,fontSize=28.sp);Text(current!!.title,Modifier.weight(1f).padding(10.dp),maxLines=1);TextButton(onClick={if(playing)player?.pause()else player?.play()}){Text(if(playing)"Ⅱ" else "▶")}}}};NavigationBar{listOf("home" to tr("مكتبتي","Library"),"favorites" to tr("المفضلة","Favorites"),"player" to tr("المشغل","Player"),"settings" to tr("المزيد","More")).forEachIndexed{i,(p,label)->NavigationBarItem(selected=page==p,onClick={page=p},icon={Text(listOf("▦","♡","♫","⋯")[i],fontSize=24.sp)},label={Text(label)})}}}}){pad->
 val modifier=Modifier.padding(pad).fillMaxSize().padding(16.dp)
 @Composable fun Rows(tracks:List<Song>){LazyColumn(Modifier.fillMaxSize()){items(tracks){s->Row(Modifier.fillMaxWidth().clickable{play(s,tracks)}.padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically){Box(Modifier.size(48.dp).background(Brush.linearGradient(listOf(accent,Color(0xFF222044))),RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center){Text("♫",color=Color.White,fontSize=25.sp)};Column(Modifier.weight(1f).padding(horizontal=12.dp)){Text(s.title,maxLines=1,fontWeight=FontWeight.SemiBold);Text(s.artist+" • "+time(s.duration),fontSize=12.sp,color=fg.copy(alpha=.65f))};TextButton(onClick={favorite(s)}){Text(if(s.id.toString() in fav)"♥" else "♡")};TextButton(onClick={selected=s;dialog="song"}){Text("⋮")}};HorizontalDivider(color=fg.copy(alpha=.08f))}}}
 when(page){
 "home"->Column(modifier){Box(Modifier.fillMaxWidth().height(125.dp).background(Brush.linearGradient(listOf(Color(0xFF24245C),accent.copy(alpha=.8f))),RoundedCornerShape(24.dp)).padding(20.dp)){Column{Text("Real Music Player",color=Color.White,fontSize=25.sp,fontWeight=FontWeight.Bold);Text(tr("موسيقاك، بطريقتك","Your music, your way"),color=Color.White);Text("♫  ∿∿∿∿∿",color=Color.White,fontSize=25.sp)}};Spacer(Modifier.height(16.dp));listOf(listOf("songs" to tr("الأغاني","Songs"),"lists" to tr("قوائم التشغيل","Playlists")),listOf("album" to tr("الألبومات","Albums"),"artist" to tr("الفنانون","Artists")),listOf("folder" to tr("المجلدات","Folders"),"queue" to tr("قائمة الانتظار","Queue"))).forEach{r->Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){r.forEach{(p,l)->ElevatedCard(onClick={page=p},modifier=Modifier.weight(1f).padding(vertical=5.dp)){Text(l,Modifier.padding(18.dp),fontWeight=FontWeight.Bold)}}}};Text(tr("جميع الأغاني","All songs")+" (${songs.size})",Modifier.padding(vertical=12.dp));if(songs.isEmpty())Button(onClick=scan){Text(tr("فحص ملفات الهاتف","Scan device"))}else Rows(songs)}
 "songs","favorites","search","queue","group"->Column(modifier){if(page=="search")OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),label={Text(tr("ابحث عن أغنية أو فنان","Search songs or artists"))});Rows(when(page){"favorites"->songs.filter{it.id.toString() in fav};"search"->songs.filter{it.title.contains(query,true)||it.artist.contains(query,true)};"queue"->queue;"group"->songs.filter{when(groupType){"album"->it.album==group;"artist"->it.artist==group;"folder"->it.folder==group;else->it.id.toString() in lists[group].orEmpty()}};else->songs})}
 "album","artist","folder","lists"->Column(modifier){if(page=="lists")Button(onClick={name="";dialog="new"}){Text(tr("إنشاء قائمة","New playlist"))};val groups=when(page){"album"->songs.map{it.album};"artist"->songs.map{it.artist};"folder"->songs.map{it.folder};else->lists.keys.toList()}.distinct().sorted();LazyColumn{items(groups){g->ListItem(headlineContent={Text(g)},leadingContent={Text("♫",color=accent)},modifier=Modifier.clickable{group=g;groupType=page;page="group"})}}}
 "player"->Column(modifier.verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally){val s=current;Box(Modifier.fillMaxWidth().height(270.dp),contentAlignment=Alignment.Center){Canvas(Modifier.fillMaxSize()){val c=center;val r=size.minDimension*.36f;for(i in 0..7)drawCircle(accent.copy(alpha=.12f),r+i*8,c,style=androidx.compose.ui.graphics.drawscope.Stroke(2f));if(style==3){drawCircle(Color(0xFF25212D),r,c);for(i in 1..8)drawCircle(accent.copy(alpha=.3f),r*i/9,c,style=androidx.compose.ui.graphics.drawscope.Stroke(1f))}};Box(Modifier.size(190.dp).background(Brush.radialGradient(listOf(accent,Color(0xFF17172D))),if(style==1||style==3)CircleShape else RoundedCornerShape(24.dp)),contentAlignment=Alignment.Center){Text(if(style==3)"◉" else if(style==2)"▣" else "♫",fontSize=90.sp,color=Color.White)}};Text(s?.title?:tr("اختر أغنية","Choose a song"),fontSize=24.sp,fontWeight=FontWeight.Bold);Text(s?.artist.orEmpty());WaveView(samples,wave,accent);Slider(value=if(duration>0)pos.toFloat()/duration else 0f,onValueChange={player?.seekTo((it*duration).toLong())});Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(time(pos));Text(time(duration))};Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){TextButton(onClick={player?.let{it.shuffleModeEnabled=!it.shuffleModeEnabled}}){Text("⤨",fontSize=24.sp)};TextButton(onClick={player?.seekToPreviousMediaItem()}){Text("|◀")};Button(onClick={if(playing)player?.pause()else player?.play()},shape=CircleShape,modifier=Modifier.size(72.dp)){Text(if(playing)"Ⅱ" else "▶",fontSize=27.sp)};TextButton(onClick={player?.seekToNextMediaItem()}){Text("▶|")};TextButton(onClick={player?.let{it.repeatMode=(it.repeatMode+1)%3}}){Text("↻",fontSize=24.sp)}};Row{TextButton(onClick={page="queue"}){Text(tr("القائمة","Queue"))};TextButton(onClick={s?.let{favorite(it)}}){Text("♡")};TextButton(onClick={page="settings"}){Text(tr("تخصيص","Customize"))};TextButton(onClick={dialog="timer"}){Text(tr("مؤقت","Timer"))}};if(s==null)Button(onClick={page="songs"}){Text(tr("المكتبة","Library"))}}
 "settings"->Column(modifier.verticalScroll(rememberScrollState())){Text(tr("المظهر","Appearance"),fontWeight=FontWeight.Bold);ListItem(headlineContent={Text(tr("الوضع الداكن","Dark mode"))},trailingContent={Switch(dark,{dark=it;prefs.edit().putBoolean("dark",it).apply()})});ListItem(headlineContent={Text("العربية / English")},trailingContent={Switch(arabic,{arabic=it;prefs.edit().putBoolean("ar",it).apply()})});Text(tr("تصميم المشغل","Player design"));listOf("Neon","Circle","Retro","Vinyl").forEachIndexed{i,l->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(style==i,{style=i;prefs.edit().putInt("style",i).apply()});Text(l,color=accents[i])}};Text(tr("الموجات الصوتية","Waveform style"));listOf("Bars","Wave","Ring","Mirror").forEachIndexed{i,l->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(wave==i,{wave=i;prefs.edit().putInt("wave",i).apply()});Text(l)}};ListItem(headlineContent={Text(tr("الموجات الحقيقية (إذن الصوت)","Live visualizer (audio permission)"))},trailingContent={Switch(visual,{visual=it;if(it)grantAudio()})});Button(onClick=scan){Text(tr("إعادة فحص الملفات","Rescan files"))};TextButton(onClick={dialog="timer"}){Text(tr("مؤقت النوم","Sleep timer"))}}
 }
 }
 if(dialog.isNotEmpty())AlertDialog(onDismissRequest={dialog=""},title={Text(when(dialog){"new"->tr("قائمة جديدة","New playlist");"timer"->tr("مؤقت النوم","Sleep timer");else->selected?.title.orEmpty()})},text={Column{when(dialog){"new"->OutlinedTextField(name,{name=it});"timer"->listOf(0,15,30,60).forEach{m->TextButton(onClick={sleep=if(m==0)0 else System.currentTimeMillis()+m*60000L;dialog=""}){Text(if(m==0)tr("إلغاء المؤقت","Cancel timer")else "$m min")}};else->{Text(tr("إضافة إلى قائمة","Add to playlist"));lists.keys.forEach{k->TextButton(onClick={selected?.let{lists=lists+(k to (lists[k].orEmpty()+it.id.toString()).distinct());saveLists()};dialog=""}){Text(k)}}}}}},confirmButton={TextButton(onClick={if(dialog=="new"&&name.isNotBlank()){lists=lists+(name.trim() to lists[name.trim()].orEmpty());saveLists()};dialog=""}){Text(tr("تم","Done"))}})
 }
}
@Composable fun WaveView(samples:ByteArray,mode:Int,color:Color){Canvas(Modifier.fillMaxWidth().height(85.dp).padding(8.dp)){val n=64;val mid=size.height/2;fun amp(i:Int):Float {
 return if(samples.isEmpty()) 0.035f else (abs((samples[i*samples.size/n].toInt() and 255)-128)/128f).coerceAtLeast(.035f)
 }
 val step=size.width/n;val path=Path();for(i in 0 until n){val a=amp(i)*mid;val x=i*step;when(mode){0->drawLine(color,Offset(x,mid-a),Offset(x,mid+a),step*.65f,StrokeCap.Round);1->{val y=mid+a*if(i%2==0)1 else -1;if(i==0)path.moveTo(x,y)else path.lineTo(x,y)};2->{val angle=i*2*PI/n;val r=mid*.55f;val c=center;drawLine(color,Offset(c.x+cos(angle).toFloat()*r,c.y+sin(angle).toFloat()*r),Offset(c.x+cos(angle).toFloat()*(r+a*.4f),c.y+sin(angle).toFloat()*(r+a*.4f)),3f)};else->{drawLine(color,Offset(x,mid),Offset(x,mid-a),step*.5f);drawLine(color.copy(alpha=.4f),Offset(x,mid),Offset(x,mid+a),step*.5f)}}};if(mode==1)drawPath(path,color,style=androidx.compose.ui.graphics.drawscope.Stroke(3f))}}
