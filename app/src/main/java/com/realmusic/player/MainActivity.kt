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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
 var dark by remember{mutableStateOf(prefs.getBoolean("dark",false))}; var arabic by remember{mutableStateOf(prefs.getBoolean("ar",true))}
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
 val accent=Orange;val bg=if(dark)Color(0xFF21191D) else Color(0xFFFFF5F1);val fg=if(dark)Color.White else Color(0xFF241C2B)
 MaterialTheme(colorScheme=if(dark)darkColorScheme(primary=accent,background=bg,surface=Color(0xFF302329))else lightColorScheme(primary=accent,background=bg,surface=Color.White)){
 CompositionLocalProvider(LocalLayoutDirection provides if(arabic) LayoutDirection.Rtl else LayoutDirection.Ltr){
 Scaffold(containerColor=bg,topBar={if(page!="home")TopAppBar(title={Text(if(page=="home")"Real Music Player" else when(page){"player"->tr("المشغل","Now playing");"settings"->tr("الإعدادات","Settings");"favorites"->tr("المفضلة","Favorites");"search"->tr("بحث","Search");"queue"->tr("قائمة الانتظار","Queue");else->tr("مكتبتي","Library")},fontWeight=FontWeight.Bold)},navigationIcon={if(page!="home")TextButton(onClick={page="home"}){Text("‹",fontSize=28.sp)}},actions={TextButton(onClick={page="search"}){Text("⌕",fontSize=25.sp)}})},bottomBar={Column(Modifier.background(bg)){if(current!=null&&page!="player"){Row(Modifier.padding(horizontal=12.dp,vertical=6.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Brush.horizontalGradient(listOf(Peach.copy(alpha=if(dark).25f else .18f),Pink.copy(alpha=.15f)))).clickable{page="player"}.padding(8.dp),verticalAlignment=Alignment.CenterVertically){SongArt(current!!,42.dp);Column(Modifier.weight(1f).padding(horizontal=8.dp)){Text(current!!.title,maxLines=1,fontWeight=FontWeight.Bold);Text(current!!.artist,maxLines=1,fontSize=11.sp)};Box(Modifier.width(55.dp)){WaveView(samples,0,Pink)};IconButton(onClick={if(playing)player?.pause()else player?.play()}){Icon(if(playing)Icons.Default.Pause else Icons.Default.PlayArrow,null,tint=Orange)}}};NavigationBar(containerColor=if(dark)Color(0xFF302329)else Color(0xFFFFEDE7)){listOf("home" to tr("المكتبة","Library"),"album" to tr("الألبومات","Albums"),"lists" to tr("قوائم","Lists"),"search" to tr("بحث","Search"),"settings" to tr("المزيد","More")).forEachIndexed{i,(p,label)->NavigationBarItem(selected=page==p,onClick={page=p},icon={Icon(listOf(Icons.Default.Home,Icons.Default.Album,Icons.Default.QueueMusic,Icons.Default.Search,Icons.Default.MoreHoriz)[i],null)},label={Text(label,fontSize=10.sp)},colors=NavigationBarItemDefaults.colors(selectedIconColor=Orange,selectedTextColor=Orange,indicatorColor=Orange.copy(alpha=.13f)))}}}}){pad->
 val modifier=Modifier.padding(pad).fillMaxSize().padding(16.dp)
 @Composable fun Rows(tracks:List<Song>){LazyColumn(Modifier.fillMaxSize()){items(tracks){s->Row(Modifier.fillMaxWidth().clickable{play(s,tracks)}.padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically){SongArt(s,48.dp);Column(Modifier.weight(1f).padding(horizontal=12.dp)){Text(s.title,maxLines=1,fontWeight=FontWeight.SemiBold);Text(s.artist+" • "+time(s.duration),fontSize=12.sp,color=fg.copy(alpha=.65f))};TextButton(onClick={favorite(s)}){Text(if(s.id.toString() in fav)"♥" else "♡")};TextButton(onClick={selected=s;dialog="song"}){Text("⋮")}};HorizontalDivider(color=fg.copy(alpha=.08f))}}}
 when(page){
 "home"->OrangeHome(songs,lists.keys.toList(),arabic,dark,{page=it},{play(it,songs)},{name="";dialog="new"},{group=it;groupType="lists";page="group"},scan)

 "songs","favorites","search","queue","group"->Column(modifier){if(page=="search")OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),label={Text(tr("ابحث عن أغنية أو فنان","Search songs or artists"))});Rows(when(page){"favorites"->songs.filter{it.id.toString() in fav};"search"->songs.filter{it.title.contains(query,true)||it.artist.contains(query,true)};"queue"->queue;"group"->songs.filter{when(groupType){"album"->it.album==group;"artist"->it.artist==group;"folder"->it.folder==group;else->it.id.toString() in lists[group].orEmpty()}};else->songs})}
 "album","artist","folder","lists"->Column(modifier){if(page=="lists")Button(onClick={name="";dialog="new"}){Text(tr("إنشاء قائمة","New playlist"))};val groups=when(page){"album"->songs.map{it.album};"artist"->songs.map{it.artist};"folder"->songs.map{it.folder};else->lists.keys.toList()}.distinct().sorted();LazyColumn{items(groups){g->ListItem(headlineContent={Text(g)},leadingContent={Text("♫",color=accent)},modifier=Modifier.clickable{group=g;groupType=page;page="group"})}}}
 "player"->Column(modifier.verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally){val s=current;Box(Modifier.fillMaxWidth().height(270.dp),contentAlignment=Alignment.Center){Canvas(Modifier.fillMaxSize()){val c=center;val r=size.minDimension*.36f;for(i in 0..7)drawCircle(accent.copy(alpha=.12f),r+i*8,c,style=androidx.compose.ui.graphics.drawscope.Stroke(2f));if(style==3){drawCircle(Color(0xFF25212D),r,c);for(i in 1..8)drawCircle(accent.copy(alpha=.3f),r*i/9,c,style=androidx.compose.ui.graphics.drawscope.Stroke(1f))}};Box(Modifier.size(190.dp).background(Brush.radialGradient(listOf(accent,if(dark)Color(0xFF39252D) else Color(0xFFFFD5C5))),if(style==1||style==3)CircleShape else RoundedCornerShape(24.dp)),contentAlignment=Alignment.Center){Text(if(style==3)"◉" else if(style==2)"▣" else "♫",fontSize=90.sp,color=Color.White)}};Text(s?.title?:tr("اختر أغنية","Choose a song"),fontSize=24.sp,fontWeight=FontWeight.Bold);Text(s?.artist.orEmpty());WaveView(samples,wave,accent);Slider(value=if(duration>0)pos.toFloat()/duration else 0f,onValueChange={player?.seekTo((it*duration).toLong())});Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(time(pos));Text(time(duration))};Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){TextButton(onClick={player?.let{it.shuffleModeEnabled=!it.shuffleModeEnabled}}){Text("⤨",fontSize=24.sp)};TextButton(onClick={player?.seekToPreviousMediaItem()}){Text("|◀")};Button(onClick={if(playing)player?.pause()else player?.play()},shape=CircleShape,modifier=Modifier.size(72.dp)){Text(if(playing)"Ⅱ" else "▶",fontSize=27.sp)};TextButton(onClick={player?.seekToNextMediaItem()}){Text("▶|")};TextButton(onClick={player?.let{it.repeatMode=(it.repeatMode+1)%3}}){Text("↻",fontSize=24.sp)}};Row{TextButton(onClick={page="queue"}){Text(tr("القائمة","Queue"))};TextButton(onClick={s?.let{favorite(it)}}){Text("♡")};TextButton(onClick={page="settings"}){Text(tr("تخصيص","Customize"))};TextButton(onClick={dialog="timer"}){Text(tr("مؤقت","Timer"))}};if(s==null)Button(onClick={page="songs"}){Text(tr("المكتبة","Library"))}}
 "settings"->Column(modifier.verticalScroll(rememberScrollState())){Text(tr("المظهر","Appearance"),fontWeight=FontWeight.Bold);ListItem(headlineContent={Text(tr("الوضع الداكن","Dark mode"))},trailingContent={Switch(dark,{dark=it;prefs.edit().putBoolean("dark",it).apply()})});ListItem(headlineContent={Text("العربية / English")},trailingContent={Switch(arabic,{arabic=it;prefs.edit().putBoolean("ar",it).apply()})});Text(tr("تصميم المشغل","Player design"));listOf("Neon","Circle","Retro","Vinyl").forEachIndexed{i,l->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(style==i,{style=i;prefs.edit().putInt("style",i).apply()});Text(l,color=accents[i])}};Text(tr("الموجات الصوتية","Waveform style"));listOf("Bars","Wave","Ring","Mirror").forEachIndexed{i,l->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(wave==i,{wave=i;prefs.edit().putInt("wave",i).apply()});Text(l)}};ListItem(headlineContent={Text(tr("الموجات الحقيقية (إذن الصوت)","Live visualizer (audio permission)"))},trailingContent={Switch(visual,{visual=it;if(it)grantAudio()})});Button(onClick=scan){Text(tr("إعادة فحص الملفات","Rescan files"))};TextButton(onClick={dialog="timer"}){Text(tr("مؤقت النوم","Sleep timer"))}}
 }
 }
 }
 if(dialog.isNotEmpty())AlertDialog(onDismissRequest={dialog=""},title={Text(when(dialog){"new"->tr("قائمة جديدة","New playlist");"timer"->tr("مؤقت النوم","Sleep timer");else->selected?.title.orEmpty()})},text={Column{when(dialog){"new"->OutlinedTextField(name,{name=it});"timer"->listOf(0,15,30,60).forEach{m->TextButton(onClick={sleep=if(m==0)0 else System.currentTimeMillis()+m*60000L;dialog=""}){Text(if(m==0)tr("إلغاء المؤقت","Cancel timer")else "$m min")}};else->{Text(tr("إضافة إلى قائمة","Add to playlist"));lists.keys.forEach{k->TextButton(onClick={selected?.let{lists=lists+(k to (lists[k].orEmpty()+it.id.toString()).distinct());saveLists()};dialog=""}){Text(k)}}}}}},confirmButton={TextButton(onClick={if(dialog=="new"&&name.isNotBlank()){lists=lists+(name.trim() to lists[name.trim()].orEmpty());saveLists()};dialog=""}){Text(tr("تم","Done"))}})
 }
}
@Composable fun WaveView(samples:ByteArray,mode:Int,color:Color){Canvas(Modifier.fillMaxWidth().height(85.dp).padding(8.dp)){val n=64;val mid=size.height/2;fun amp(i:Int):Float {
 return if(samples.isEmpty()) 0.035f else (abs((samples[i*samples.size/n].toInt() and 255)-128)/128f).coerceAtLeast(.035f)
 }
 val step=size.width/n;val path=Path();for(i in 0 until n){val a=amp(i)*mid;val x=i*step;when(mode){0->drawLine(color,Offset(x,mid-a),Offset(x,mid+a),step*.65f,StrokeCap.Round);1->{val y=mid+a*if(i%2==0)1 else -1;if(i==0)path.moveTo(x,y)else path.lineTo(x,y)};2->{val angle=i*2*PI/n;val r=mid*.55f;val c=center;drawLine(color,Offset(c.x+cos(angle).toFloat()*r,c.y+sin(angle).toFloat()*r),Offset(c.x+cos(angle).toFloat()*(r+a*.4f),c.y+sin(angle).toFloat()*(r+a*.4f)),3f)};else->{drawLine(color,Offset(x,mid),Offset(x,mid-a),step*.5f);drawLine(color.copy(alpha=.4f),Offset(x,mid),Offset(x,mid+a),step*.5f)}}};if(mode==1)drawPath(path,color,style=androidx.compose.ui.graphics.drawscope.Stroke(3f))}}

private val Orange=Color(0xFFFF7900)
private val Pink=Color(0xFFFF536B)
private val Peach=Color(0xFFFFB49B)
@Composable private fun SongArt(song:Song,size:Dp){
 val context=LocalContext.current
 val art by produceState<android.graphics.Bitmap?>(null,song.id){value=withContext(Dispatchers.IO){runCatching{val r=android.media.MediaMetadataRetriever();try{r.setDataSource(context,ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,song.id));r.embeddedPicture?.let{bytes->val opts=android.graphics.BitmapFactory.Options().apply{inSampleSize=2};android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)}}finally{r.release()}}.getOrNull()}}
 Box(Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(listOf(Peach,Pink))),contentAlignment=Alignment.Center){if(art!=null)Image(art!!.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)else Icon(Icons.Default.MusicNote,null,tint=Color.White,modifier=Modifier.size(size*.55f))}
}
@Composable private fun OrangeHome(songs:List<Song>,lists:List<String>,ar:Boolean,dark:Boolean,nav:(String)->Unit,play:(Song)->Unit,newList:()->Unit,openList:(String)->Unit,scan:()->Unit){
 fun t(a:String,b:String)=if(ar)a else b
 val panel=if(dark)Color(0xFF302329)else Color(0xFFFFFAF8)
 val ink=if(dark)Color.White else Color(0xFF251B29)
 LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=12.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
 item{Box(Modifier.fillMaxWidth().height(205.dp).background(Brush.verticalGradient(listOf(if(dark)Color(0xFF543039)else Color(0xFFFFD9CF),panel)))){
 Canvas(Modifier.fillMaxSize()){for(i in 0..5){val p=Path();p.moveTo(0f,size.height*.76f+i*7);p.cubicTo(size.width*.28f,size.height*.44f+i*7,size.width*.63f,size.height*1.08f-i*8,size.width,size.height*.56f+i*6);p.lineTo(size.width,size.height);p.lineTo(0f,size.height);p.close();drawPath(p,Brush.horizontalGradient(listOf(Pink.copy(alpha=.10f),Orange.copy(alpha=.12f))))}}
 Row(Modifier.fillMaxWidth().padding(8.dp),horizontalArrangement=Arrangement.SpaceBetween){IconButton(onClick={nav("settings")}){Icon(Icons.Default.Menu,t("القائمة","Menu"),tint=ink)};IconButton(onClick={nav("search")}){Icon(Icons.Default.Search,t("بحث","Search"),tint=ink)}}
 Column(Modifier.align(Alignment.Center).padding(bottom=18.dp),horizontalAlignment=Alignment.CenterHorizontally){Icon(Icons.Default.Headphones,null,tint=Orange,modifier=Modifier.size(58.dp));Text("Real Music Player",fontSize=25.sp,fontWeight=FontWeight.ExtraBold,color=ink);Text(t("مشغل الموسيقى الاحترافي","Your music, your way"),color=ink.copy(alpha=.75f),fontSize=13.sp)}
 }}
 item{Row(Modifier.fillMaxWidth().padding(horizontal=10.dp),horizontalArrangement=Arrangement.spacedBy(7.dp)){val keys=listOf("songs","album","artist","folder");val labels=listOf(t("الأغاني","Songs"),t("الألبومات","Albums"),t("الفنانون","Artists"),t("المجلدات","Folders"));val counts=listOf(songs.size,songs.map{it.album}.distinct().size,songs.map{it.artist}.distinct().size,songs.map{it.folder}.distinct().size);val icons=listOf(Icons.Default.MusicNote,Icons.Default.Album,Icons.Default.Person,Icons.Default.Folder);val colors=listOf(Color(0xFFC43CE8),Orange,Color(0xFF8751E5),Color(0xFFDA7428));keys.forEachIndexed{i,k->Column(Modifier.weight(1f).shadow(3.dp,RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(panel).clickable{nav(k)}.padding(vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally){Box(Modifier.size(48.dp).background(Brush.radialGradient(listOf(colors[i].copy(alpha=.35f),colors[i].copy(alpha=.08f))),CircleShape),contentAlignment=Alignment.Center){Icon(icons[i],null,tint=colors[i],modifier=Modifier.size(28.dp))};Text(labels[i],fontSize=11.sp,fontWeight=FontWeight.Bold,color=ink,maxLines=1);Text(counts[i].toString(),fontSize=11.sp,color=ink.copy(alpha=.65f))}}}}
 item{Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically){Text(t("الأغاني","Songs"),Modifier.weight(1f),fontSize=20.sp,fontWeight=FontWeight.Bold,color=ink);TextButton(onClick={nav("songs")}){Text(t("عرض الكل","See all"))}}}
 if(songs.isEmpty())item{Column(Modifier.fillMaxWidth().padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally){Text(t("لا توجد ملفات صوتية","No audio files"));Button(onClick=scan){Text(t("فحص الهاتف","Scan device"))}}}
 items(songs.take(3)){song->Row(Modifier.padding(horizontal=12.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(panel).clickable{play(song)}.padding(8.dp),verticalAlignment=Alignment.CenterVertically){SongArt(song,48.dp);Column(Modifier.weight(1f).padding(horizontal=10.dp)){Text(song.title,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis,color=ink);Text(song.artist,fontSize=12.sp,maxLines=1,color=ink.copy(alpha=.65f))};IconButton(onClick={play(song)}){Icon(Icons.Default.PlayCircle,null,tint=Pink)}}}
 item{Text(t("قوائم التشغيل","Playlists"),Modifier.padding(horizontal=16.dp),fontSize=20.sp,fontWeight=FontWeight.Bold,color=ink)}
 item{LazyRow(contentPadding=PaddingValues(horizontal=12.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)){item{PlaylistTile(t("المفضلة","Favorites"),Pink,Icons.Default.Favorite){nav("favorites")}};items(lists){label->PlaylistTile(label,Orange,Icons.Default.QueueMusic){openList(label)}};item{PlaylistTile(t("جديدة","New"),Color(0xFFBA62DC),Icons.Default.Add,newList)}}}
 }
}
@Composable private fun PlaylistTile(label:String,color:Color,icon:androidx.compose.ui.graphics.vector.ImageVector,action:()->Unit){Column(Modifier.size(94.dp).clip(RoundedCornerShape(18.dp)).background(Brush.verticalGradient(listOf(color.copy(alpha=.65f),color))).clickable(onClick=action).padding(8.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){Icon(icon,null,tint=Color.White,modifier=Modifier.size(32.dp));Text(label,color=Color.White,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)}}
