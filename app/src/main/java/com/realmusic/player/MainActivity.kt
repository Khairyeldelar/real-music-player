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
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.geometry.CornerRadius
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
 val accent=Raspberry;val bg=if(dark)Color(0xFF21191D) else Color(0xFFFAF7F4);val fg=if(dark)Color.White else Color(0xFF211B20)
 MaterialTheme(colorScheme=if(dark)darkColorScheme(primary=accent,background=bg,surface=Color(0xFF302329))else lightColorScheme(primary=accent,background=bg,surface=Color.White)){
 CompositionLocalProvider(LocalLayoutDirection provides if(arabic) LayoutDirection.Rtl else LayoutDirection.Ltr){
 Scaffold(containerColor=bg,topBar={if(page!="home"&&page!="player")TopAppBar(title={Text(if(page=="home")"Real Music Player" else when(page){"player"->tr("المشغل","Now playing");"settings"->tr("الإعدادات","Settings");"favorites"->tr("المفضلة","Favorites");"search"->tr("بحث","Search");"queue"->tr("قائمة الانتظار","Queue");else->tr("مكتبتي","Library")},fontWeight=FontWeight.Bold)},navigationIcon={if(page!="home")TextButton(onClick={page="home"}){Text("‹",fontSize=28.sp)}},actions={TextButton(onClick={page="search"}){Text("⌕",fontSize=25.sp)}})},bottomBar={
 if(page!="player") Column(Modifier.background(bg).navigationBarsPadding()){
  val miniSong=current ?: songs.firstOrNull()
  if(miniSong!=null) RaspberryMini(playing,miniSong.id.toString() in fav,player?.shuffleModeEnabled==true,
   {favorite(miniSong)},{player?.seekToPreviousMediaItem()},
   {if(current==null){play(miniSong,songs);page="home"}else if(playing)player?.pause()else player?.play()},
   {player?.seekToNextMediaItem()},{player?.let{it.shuffleModeEnabled=!it.shuffleModeEnabled}},{page="player"},arabic)
  Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=7.dp),horizontalArrangement=Arrangement.SpaceEvenly){
   val destinations=listOf("home" to tr("المكتبة","Library"),"lists" to tr("قوائمي","My lists"),"favorites" to tr("المفضلة","Favorites"),"settings" to tr("المزيد","More"))
   val icons=listOf(Icons.Default.MusicNote,Icons.Default.QueueMusic,Icons.Default.FavoriteBorder,Icons.Default.MoreHoriz)
   destinations.forEachIndexed{i,(p,label)->
    val active=page==p || (p=="home" && page in listOf("songs","album","artist","folder","group","search","queue"))
    Column(Modifier.weight(1f).padding(horizontal=3.dp).clip(RoundedCornerShape(18.dp)).background(if(active) Raspberry.copy(alpha=.12f) else Color.Transparent).clickable{page=p}.padding(vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally){
     Icon(icons[i],label,tint=if(active) Raspberry else fg,modifier=Modifier.size(25.dp))
     Text(label,fontSize=11.sp,fontWeight=FontWeight.SemiBold,color=if(active) Raspberry else fg)
    }
   }
  }
 }
 }){pad->
 val modifier=Modifier.padding(pad).fillMaxSize().padding(16.dp)
 @Composable fun Rows(tracks:List<Song>){LazyColumn(Modifier.fillMaxSize()){items(tracks){s->Row(Modifier.fillMaxWidth().clickable{play(s,tracks)}.padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically){SongArt(s,48.dp);Column(Modifier.weight(1f).padding(horizontal=12.dp)){Text(s.title,maxLines=1,fontWeight=FontWeight.SemiBold);Text(s.artist+" • "+time(s.duration),fontSize=12.sp,color=fg.copy(alpha=.65f))};TextButton(onClick={favorite(s)}){Text(if(s.id.toString() in fav)"♥" else "♡")};TextButton(onClick={selected=s;dialog="song"}){Text("⋮")}};HorizontalDivider(color=fg.copy(alpha=.08f))}}}
 when(page){
 "home"->RaspberryHome(songs,current,playing,arabic,dark,Modifier.padding(pad),
  {s,tracks->if(current?.id==s.id) page="player" else {play(s,tracks);page="home"}},
  {selected=it;dialog="song"},{page="search"},
  {tracks->if(tracks.isNotEmpty()){player?.let{it.shuffleModeEnabled=true};play(tracks.random(),tracks);page="home"}},scan,
  {g,type->group=g;groupType=type;page="group"})

 "songs","favorites","search","queue","group"->Column(modifier){if(page=="search")OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),label={Text(tr("ابحث عن أغنية أو فنان","Search songs or artists"))});Rows(when(page){"favorites"->songs.filter{it.id.toString() in fav};"search"->songs.filter{it.title.contains(query,true)||it.artist.contains(query,true)};"queue"->queue;"group"->songs.filter{when(groupType){"album"->it.album==group;"artist"->it.artist==group;"folder"->it.folder==group;else->it.id.toString() in lists[group].orEmpty()}};else->songs})}
 "album","artist","folder","lists"->Column(modifier){if(page=="lists")Button(onClick={name="";dialog="new"}){Text(tr("إنشاء قائمة","New playlist"))};val groups=when(page){"album"->songs.map{it.album};"artist"->songs.map{it.artist};"folder"->songs.map{it.folder};else->lists.keys.toList()}.distinct().sorted();LazyColumn{items(groups){g->ListItem(headlineContent={Text(g)},leadingContent={Text("♫",color=accent)},modifier=Modifier.clickable{group=g;groupType=page;page="group"})}}}
 "player"->FloatingPlayer(current,playing,pos,duration,samples,wave,style,dark,arabic,current?.id?.toString()?.let{it in fav}==true,player?.shuffleModeEnabled==true,player?.repeatMode?:0,Modifier.padding(pad),{page="home"},{page="settings"},{page="queue"},{current?.let{favorite(it)}},{if(playing)player?.pause()else if(current!=null)player?.play()else page="songs"},{player?.seekToPreviousMediaItem()},{player?.seekToNextMediaItem()},{player?.let{it.shuffleModeEnabled=!it.shuffleModeEnabled}},{player?.let{it.repeatMode=(it.repeatMode+1)%3}},{player?.seekTo((it*duration).toLong())},{dialog="timer"},{dialog="waves"})
 "settings"->Column(modifier.verticalScroll(rememberScrollState())){Text(tr("المظهر","Appearance"),fontWeight=FontWeight.Bold);ListItem(headlineContent={Text(tr("الوضع الداكن","Dark mode"))},trailingContent={Switch(dark,{dark=it;prefs.edit().putBoolean("dark",it).apply()})});ListItem(headlineContent={Text("العربية / English")},trailingContent={Switch(arabic,{arabic=it;prefs.edit().putBoolean("ar",it).apply()})});Text(tr("تصميم المشغل","Player design"));listOf("Sky 3D","Circle","Retro","Vinyl").forEachIndexed{i,l->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(style==i,{style=i;prefs.edit().putInt("style",i).apply()});Text(l,color=accents[i])}};Text(tr("الموجات الصوتية","Waveform style"));listOf("Bars","Wave","Ring","Mirror").forEachIndexed{i,l->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(wave==i,{wave=i;prefs.edit().putInt("wave",i).apply()});Text(l)}};ListItem(headlineContent={Text(tr("الموجات الحقيقية (إذن الصوت)","Live visualizer (audio permission)"))},trailingContent={Switch(visual,{visual=it;if(it)grantAudio()})});Button(onClick=scan){Text(tr("إعادة فحص الملفات","Rescan files"))};TextButton(onClick={dialog="timer"}){Text(tr("مؤقت النوم","Sleep timer"))}}
 }
 }
 }
 if(dialog.isNotEmpty())AlertDialog(onDismissRequest={dialog=""},title={Text(when(dialog){"new"->tr("قائمة جديدة","New playlist");"timer"->tr("مؤقت النوم","Sleep timer");"waves"->tr("الموجات الصوتية","Visualizer");else->selected?.title.orEmpty()})},text={Column{when(dialog){"new"->OutlinedTextField(name,{name=it});"waves"->{listOf("Bars","Wave","Ring","Mirror").forEachIndexed{i,label->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(wave==i,{wave=i;prefs.edit().putInt("wave",i).apply()});Text(label)}};TextButton(onClick={visual=true;grantAudio()}){Text(tr("تفعيل الموجات الحقيقية","Enable live audio"))}};"timer"->listOf(0,15,30,60).forEach{m->TextButton(onClick={sleep=if(m==0)0 else System.currentTimeMillis()+m*60000L;dialog=""}){Text(if(m==0)tr("إلغاء المؤقت","Cancel timer")else "$m min")}};else->{selected?.let{s->TextButton(onClick={favorite(s);dialog=""}){Text(if(s.id.toString() in fav)tr("إزالة من المفضلة","Remove from favorites")else tr("إضافة إلى المفضلة","Add to favorites"))}};Text(tr("إضافة إلى قائمة","Add to playlist"));lists.keys.forEach{k->TextButton(onClick={selected?.let{lists=lists+(k to (lists[k].orEmpty()+it.id.toString()).distinct());saveLists()};dialog=""}){Text(k)}}}}}},confirmButton={TextButton(onClick={if(dialog=="new"&&name.isNotBlank()){lists=lists+(name.trim() to lists[name.trim()].orEmpty());saveLists()};dialog=""}){Text(tr("تم","Done"))}})
 }
}
@Composable fun WaveView(samples:ByteArray,mode:Int,color:Color){Canvas(Modifier.fillMaxWidth().height(85.dp).padding(8.dp)){val n=64;val mid=size.height/2;fun amp(i:Int):Float {
 return if(samples.isEmpty()) 0.035f else (abs((samples[i*samples.size/n].toInt() and 255)-128)/128f).coerceAtLeast(.035f)
 }
 val step=size.width/n;val path=Path();for(i in 0 until n){val a=amp(i)*mid;val x=i*step;when(mode){0->drawLine(color,Offset(x,mid-a),Offset(x,mid+a),step*.65f,StrokeCap.Round);1->{val y=mid+a*if(i%2==0)1 else -1;if(i==0)path.moveTo(x,y)else path.lineTo(x,y)};2->{val angle=i*2*PI/n;val r=mid*.55f;val c=center;drawLine(color,Offset(c.x+cos(angle).toFloat()*r,c.y+sin(angle).toFloat()*r),Offset(c.x+cos(angle).toFloat()*(r+a*.4f),c.y+sin(angle).toFloat()*(r+a*.4f)),3f)};else->{drawLine(color,Offset(x,mid),Offset(x,mid-a),step*.5f);drawLine(color.copy(alpha=.4f),Offset(x,mid),Offset(x,mid+a),step*.5f)}}};if(mode==1)drawPath(path,color,style=androidx.compose.ui.graphics.drawscope.Stroke(3f))}}

private val Raspberry=Color(0xFFAD2452)
private val RoseLight=Color(0xFFFFDFE9)
private val Orange=Color(0xFFFF7900)
private val Pink=Color(0xFFFF536B)
private val Peach=Color(0xFFFFB49B)
@Composable private fun SongArt(song:Song,size:Dp){
 TrackCover(song,Modifier.size(size),size*.55f)
}
@Composable private fun TrackCover(song:Song,modifier:Modifier,iconSize:Dp){
 val context=LocalContext.current
 val art by produceState<android.graphics.Bitmap?>(null,song.id){value=withContext(Dispatchers.IO){runCatching{val r=android.media.MediaMetadataRetriever();try{r.setDataSource(context,ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,song.id));r.embeddedPicture?.let{bytes->val opts=android.graphics.BitmapFactory.Options().apply{inSampleSize=2};android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)}}finally{r.release()}}.getOrNull()}}
 Box(modifier.clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(listOf(Color(0xFF83D4F5),Raspberry))),contentAlignment=Alignment.Center){if(art!=null)Image(art!!.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)else Icon(Icons.Default.MusicNote,null,tint=Color.White,modifier=Modifier.size(iconSize))}
}

@Composable private fun RaspberryHome(
 songs:List<Song>,current:Song?,playing:Boolean,ar:Boolean,dark:Boolean,modifier:Modifier,
 play:(Song,List<Song>)->Unit,menu:(Song)->Unit,search:()->Unit,shuffle:(List<Song>)->Unit,
 scan:()->Unit,openGroup:(String,String)->Unit
){
 fun t(a:String,b:String)=if(ar)a else b
 val ink=if(dark)Color(0xFFFFF4F7) else Color(0xFF211B20)
 val muted=ink.copy(alpha=.62f)
 val keyColor=if(dark)Color(0xFFFF9CBD) else Raspberry
 val paper=if(dark)Color(0xFF33252D) else Color(0xFFFFFCFA)
 var tab by remember{mutableIntStateOf(0)}
 var sort by remember{mutableIntStateOf(0)}
 var sortOpen by remember{mutableStateOf(false)}
 val tracks=remember(songs,sort){when(sort){1->songs.sortedBy{it.artist.lowercase()};2->songs.sortedBy{it.duration};3->songs.sortedByDescending{it.duration};else->songs.sortedBy{it.title.lowercase()}}}
 val types=listOf("songs","artist","album","folder")
 val labels=listOf(t("الأغاني","Songs"),t("الفنانون","Artists"),t("الألبومات","Albums"),t("المجلدات","Folders"))
 Column(modifier.fillMaxSize().padding(horizontal=16.dp)){
  Row(Modifier.fillMaxWidth().height(62.dp),verticalAlignment=Alignment.CenterVertically){
   Text(t("المكتبة","Library"),Modifier.weight(1f),fontSize=27.sp,fontWeight=FontWeight.ExtraBold,color=ink)
   Box{
    IconButton(onClick={sortOpen=true}){Icon(Icons.Default.Sort,t("ترتيب","Sort"),tint=ink)}
    DropdownMenu(expanded=sortOpen,onDismissRequest={sortOpen=false}){
     listOf(t("الاسم","Title"),t("الفنان","Artist"),t("الأقصر مدة","Shortest"),t("الأطول مدة","Longest")).forEachIndexed{i,label->
      DropdownMenuItem(text={Text(label)},onClick={sort=i;sortOpen=false},trailingIcon={if(sort==i)Icon(Icons.Default.Check,null,tint=keyColor)})
     }
    }
   }
   IconButton(onClick=search){Icon(Icons.Default.Search,t("بحث","Search"),tint=ink)}
   Box(Modifier.size(42.dp).shadow(5.dp,RoundedCornerShape(12.dp))
    .clip(RoundedCornerShape(12.dp)).background(Brush.verticalGradient(listOf(Color(0xFFC94A74),Color(0xFF8C1740))))
    .clickable{shuffle(tracks)}.padding(9.dp),contentAlignment=Alignment.Center){
    Icon(Icons.Default.Shuffle,t("تشغيل عشوائي","Shuffle"),tint=Color.White)
   }
  }
  // Raised, unified segmented capsule inspired by concept 14.
  Row(Modifier.fillMaxWidth().padding(top=5.dp,bottom=15.dp)
   .shadow(3.dp,RoundedCornerShape(28.dp)).clip(RoundedCornerShape(28.dp))
   .background(Brush.verticalGradient(if(dark)listOf(Color(0xFF59404E),Color(0xFF382630))else listOf(Color(0xFFFFF4F8),Color(0xFFF7D8E3))))
   .border(1.dp,Color.White.copy(alpha=if(dark).09f else .70f),RoundedCornerShape(28.dp)).padding(3.dp),
   verticalAlignment=Alignment.CenterVertically){
   labels.forEachIndexed{i,label->
    val active=i==tab
    Box(Modifier.weight(1f).height(41.dp).then(if(active)Modifier.shadow(2.dp,RoundedCornerShape(24.dp))else Modifier)
     .clip(RoundedCornerShape(24.dp)).background(if(active)Brush.verticalGradient(listOf(Color(0xFFC54270),Color(0xFF941B48)))else Brush.verticalGradient(listOf(Color.Transparent,Color.Transparent)))
     .clickable{tab=i},contentAlignment=Alignment.Center){
     Text(label,fontSize=12.sp,fontWeight=FontWeight.Bold,color=if(active)Color.White else ink,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
   }
  }
  if(songs.isEmpty()){
   Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
    Icon(Icons.Default.MusicNote,null,tint=keyColor,modifier=Modifier.size(52.dp))
    Text(t("لا توجد ملفات صوتية","No audio files"),color=ink,modifier=Modifier.padding(12.dp))
    Button(onClick=scan){Text(t("فحص الهاتف","Scan device"))}
   }
  }else if(tab==0){
   LazyColumn(Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).background(paper),
    contentPadding=PaddingValues(horizontal=4.dp,vertical=4.dp)){
    items(tracks,key={it.id}){s->
     val active=current?.id==s.id
     val shape=RoundedCornerShape(19.dp)
     Row(Modifier.fillMaxWidth().padding(vertical=2.dp)
      .then(if(active)Modifier.shadow(5.dp,shape)else Modifier)
      .clip(shape).background(if(active)Brush.verticalGradient(if(dark)listOf(Color(0xFF73354D),Color(0xFF502A3D))else listOf(Color(0xFFFFEDF3),Color(0xFFF6CDDC)))else Brush.verticalGradient(listOf(Color.Transparent,Color.Transparent)))
      .clickable{play(s,tracks)}.padding(horizontal=8.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically){
      Box(Modifier.shadow(3.dp,RoundedCornerShape(11.dp))){SongArt(s,52.dp)}
      Column(Modifier.weight(1f).padding(horizontal=10.dp)){
       Text(s.title,fontSize=15.sp,fontWeight=FontWeight.Bold,color=if(active)keyColor else ink,maxLines=1,overflow=TextOverflow.Ellipsis)
       Text(s.artist,fontSize=12.sp,color=muted,maxLines=1,overflow=TextOverflow.Ellipsis)
      }
      Text(time(s.duration),fontSize=12.sp,color=muted,fontWeight=FontWeight.Medium)
      if(active&&playing){
       Box(Modifier.size(42.dp).clickable{play(s,tracks)},contentAlignment=Alignment.Center){
        Icon(Icons.Default.GraphicEq,t("يتم التشغيل","Playing"),tint=keyColor,modifier=Modifier.size(23.dp))
       }
      }else IconButton(onClick={menu(s)},modifier=Modifier.size(42.dp)){Icon(Icons.Default.MoreVert,t("خيارات الأغنية","Song options"),tint=ink)}
     }
     if(!active)HorizontalDivider(Modifier.padding(horizontal=9.dp),color=ink.copy(alpha=.055f))
    }
   }
  }else{
   val groups=remember(songs,tab){songs.groupBy{when(tab){1->it.artist;2->it.album;else->it.folder}}.toSortedMap()}
   LazyColumn(Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).background(paper),contentPadding=PaddingValues(4.dp)){
    items(groups.entries.toList(),key={it.key}){entry->
     Row(Modifier.fillMaxWidth().clickable{openGroup(entry.key,types[tab])}.padding(10.dp),verticalAlignment=Alignment.CenterVertically){
      if(tab==2){SongArt(entry.value.first(),50.dp)}else{
       Box(Modifier.size(50.dp).shadow(3.dp,RoundedCornerShape(12.dp)).background(Brush.verticalGradient(listOf(if(dark)Color(0xFF75435B)else RoseLight,if(dark)Color(0xFF4D293B)else Color(0xFFFFC4D8))),RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center){
        Icon(if(tab==1)Icons.Default.Person else Icons.Default.Folder,null,tint=keyColor,modifier=Modifier.size(27.dp))
       }
      }
      Column(Modifier.weight(1f).padding(horizontal=12.dp)){
       Text(entry.key,fontWeight=FontWeight.Bold,color=ink,maxLines=1,overflow=TextOverflow.Ellipsis)
       Text("${entry.value.size} "+t("أغنية","songs"),fontSize=12.sp,color=muted)
      }
      Icon(Icons.Default.KeyboardArrowLeft,null,tint=muted)
     }
     HorizontalDivider(color=ink.copy(alpha=.055f))
    }
   }
  }
 }
}

@Composable private fun RaspberryMini(
 playing:Boolean,favorite:Boolean,shuffled:Boolean,
 fav:()->Unit,previous:()->Unit,toggle:()->Unit,next:()->Unit,shuffle:()->Unit,open:()->Unit,ar:Boolean
){
 fun t(a:String,b:String)=if(ar)a else b
 val capsule=RoundedCornerShape(34.dp)
 Box(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=7.dp)){
  Row(Modifier.fillMaxWidth().height(62.dp).align(Alignment.Center)
   .shadow(7.dp,capsule).clip(capsule)
   .background(Brush.verticalGradient(listOf(Color(0xFFD04B79),Color(0xFFAC2451),Color(0xFF7C153D))))
   .border(1.dp,Color(0xFFCD6386),capsule).clickable(onClick=open)
   .padding(horizontal=8.dp),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
   IconButton(onClick=shuffle){Icon(Icons.Default.Shuffle,t("عشوائي","Shuffle"),tint=if(shuffled)Color(0xFFFFBDD4)else Color.White)}
   IconButton(onClick=next){Icon(Icons.Default.SkipNext,t("التالي","Next"),tint=Color.White)}
   Spacer(Modifier.width(60.dp))
   IconButton(onClick=previous){Icon(Icons.Default.SkipPrevious,t("السابق","Previous"),tint=Color.White)}
   IconButton(onClick=fav){Icon(if(favorite)Icons.Default.Favorite else Icons.Default.FavoriteBorder,t("المفضلة","Favorite"),tint=Color.White)}
  }
  Box(Modifier.align(Alignment.Center).size(66.dp).shadow(8.dp,CircleShape).clip(CircleShape)
   .background(Brush.verticalGradient(listOf(Color(0xFFFFF6F9),Color(0xFFFFCEE0))))
   .border(5.dp,Color(0xFFCB4B77),CircleShape).clickable(onClick=toggle),
   contentAlignment=Alignment.Center){
   Icon(if(playing)Icons.Default.Pause else Icons.Default.PlayArrow,t("تشغيل أو إيقاف","Play or pause"),tint=Raspberry,modifier=Modifier.size(31.dp))
  }
 }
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

private val SkyBlue=Color(0xFF50C8F4)
private val SkyDeep=Color(0xFF1089B8)
private val SkyPale=Color(0xFFDDF4FF)

@Composable private fun SkyPlayer(
 song:Song?,playing:Boolean,pos:Long,duration:Long,samples:ByteArray,wave:Int,dark:Boolean,ar:Boolean,
 favorite:Boolean,shuffle:Boolean,repeat:Int,modifier:Modifier,back:()->Unit,settings:()->Unit,
 queue:()->Unit,fav:()->Unit,toggle:()->Unit,prev:()->Unit,next:()->Unit,shuffleAction:()->Unit,
 repeatAction:()->Unit,seek:(Float)->Unit,timer:()->Unit,waves:()->Unit
){
 fun t(a:String,b:String)=if(ar)a else b
 val ink=if(dark)Color(0xFFFFE4ED)else Color(0xFF84183D)
 val secondary=if(dark)Color(0xFFD9EBF8)else Color(0xFF222936)
 val background=if(dark)listOf(Color(0xFF35242D),Color(0xFF241D26))else listOf(Color(0xFFFFF4ED),Color(0xFFFAF7F4))
 val coverShape=RoundedCornerShape(28.dp)
 BoxWithConstraints(modifier.fillMaxSize().background(Brush.verticalGradient(background))){
  val available=maxHeight
  val headerHeight=52.dp
  val topGap=(available*.055f).coerceIn(15.dp,43.dp)
  val cardHeight=(available*.24f).coerceIn(132.dp,190.dp)
  val spectrumHeight=(available*.15f).coerceIn(76.dp,120.dp)
  val gap=(available*.035f).coerceIn(12.dp,27.dp)
  Canvas(Modifier.fillMaxSize()){
   val h=size.height;val w=size.width
   val soft=Path().apply{
    moveTo(0f,h*.89f);cubicTo(w*.24f,h*.98f,w*.48f,h*.99f,w*.70f,h*.945f)
    cubicTo(w*.84f,h*.91f,w*.94f,h*.91f,w,h*.88f);lineTo(w,h);lineTo(0f,h);close()
   }
   drawPath(soft,Brush.verticalGradient(listOf(SkyPale,SkyBlue.copy(alpha=.65f)),startY=h*.87f,endY=h))
   val front=Path().apply{
    moveTo(0f,h*.925f);cubicTo(w*.28f,h*1.01f,w*.51f,h*.995f,w*.74f,h*.963f)
    cubicTo(w*.84f,h*.948f,w*.94f,h*.937f,w,h*.95f);lineTo(w,h);lineTo(0f,h);close()
   }
   drawPath(front,Brush.horizontalGradient(listOf(Color(0xFF51C6F0),Color(0xFFB5E9FC),Color(0xFF83D8F7))))
   drawPath(front,Color.White.copy(alpha=.75f),style=androidx.compose.ui.graphics.drawscope.Stroke(1.3.dp.toPx()))
  }
  Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp),
   horizontalAlignment=Alignment.CenterHorizontally){
   Row(Modifier.fillMaxWidth().height(headerHeight),verticalAlignment=Alignment.CenterVertically){
    IconButton(onClick=back){Icon(Icons.Default.KeyboardArrowDown,t("رجوع","Back"),tint=ink,modifier=Modifier.size(28.dp))}
    Text(t("المشغل","Now playing"),Modifier.weight(1f),color=ink,fontWeight=FontWeight.ExtraBold,fontSize=22.sp,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
    IconButton(onClick=settings){Icon(Icons.Default.Settings,t("الإعدادات","Settings"),tint=ink,modifier=Modifier.size(27.dp))}
   }
   Spacer(Modifier.height(topGap))
   // The horizontal, sculpted sky-blue album panel from reference 5.
   CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){
    Row(Modifier.fillMaxWidth().height(cardHeight)
     .shadow(13.dp,coverShape).clip(coverShape)
     .background(Brush.verticalGradient(if(dark)listOf(Color(0xFF527C92),Color(0xFF294B65))else listOf(Color(0xFFD8F5FF),Color(0xFFACE0F4),Color(0xFF8CC6DE))))
     .border(2.dp,Color(0xFFE9FBFF),coverShape).padding(11.dp),
     verticalAlignment=Alignment.CenterVertically){
     Box(Modifier.weight(1.42f).fillMaxHeight(.91f).shadow(5.dp,RoundedCornerShape(15.dp))
      .clip(RoundedCornerShape(15.dp)).border(1.dp,Color.White.copy(alpha=.8f),RoundedCornerShape(15.dp)),contentAlignment=Alignment.Center){
      if(song!=null)TrackCover(song,Modifier.fillMaxSize(),52.dp)
      else Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(SkyDeep,Raspberry))),contentAlignment=Alignment.Center){Icon(Icons.Default.MusicNote,null,tint=Color.White,modifier=Modifier.size(52.dp))}
     }
     Box(Modifier.padding(horizontal=10.dp).width(1.dp).fillMaxHeight(.76f).background(Color(0xFF70A6BD).copy(alpha=.65f)))
     CompositionLocalProvider(LocalLayoutDirection provides if(ar)LayoutDirection.Rtl else LayoutDirection.Ltr){
      Column(Modifier.weight(1f).fillMaxHeight(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
       Text(song?.title?:t("اختر أغنية","Choose a song"),fontSize=20.sp,fontWeight=FontWeight.ExtraBold,color=ink,maxLines=2,overflow=TextOverflow.Ellipsis,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
       Text(song?.artist.orEmpty(),fontSize=14.sp,color=secondary,maxLines=1,overflow=TextOverflow.Ellipsis)
       Spacer(Modifier.height(11.dp))
       Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally)){
        SkyButton(Icons.Default.QueueMusic,t("قائمة التشغيل","Queue"),false,queue)
        SkyButton(if(favorite)Icons.Default.Favorite else Icons.Default.FavoriteBorder,t("المفضلة","Favorite"),true,fav)
       }
      }
     }
    }
   }
   Spacer(Modifier.height(gap+8.dp))
   if(wave==0) SkySpectrum(samples,playing,Modifier.fillMaxWidth().height(spectrumHeight).clickable(onClick=waves))
   else Box(Modifier.fillMaxWidth().height(spectrumHeight).clickable(onClick=waves),contentAlignment=Alignment.Center){WaveView(samples,wave,SkyDeep)}
   Spacer(Modifier.height(gap/2))
   CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){
    Row(Modifier.fillMaxWidth().height(43.dp),verticalAlignment=Alignment.CenterVertically){
     Text(time(pos),fontSize=12.sp,fontWeight=FontWeight.Bold,color=secondary)
     Slider(value=if(duration>0)(pos.toFloat()/duration).coerceIn(0f,1f)else 0f,onValueChange=seek,
      enabled=duration>0,modifier=Modifier.weight(1f).padding(horizontal=9.dp),
      colors=SliderDefaults.colors(thumbColor=Color(0xFFFFDCE9),activeTrackColor=Raspberry,inactiveTrackColor=Color(0xFFB5C7D0)))
     Text(time(duration),fontSize=12.sp,fontWeight=FontWeight.Bold,color=secondary)
    }
    Spacer(Modifier.height(gap))
    val dockShape=RoundedCornerShape(40.dp)
    Box(Modifier.fillMaxWidth().height(83.dp),contentAlignment=Alignment.Center){
     Row(Modifier.fillMaxWidth().height(77.dp).shadow(10.dp,dockShape).clip(dockShape)
      .background(Brush.verticalGradient(listOf(Color(0xFFFFEFF5),Color(0xFFF9CCD9),Color(0xFFE7AFBF))))
      .border(1.5.dp,Color(0xFFFFF6FA),dockShape).padding(horizontal=9.dp),
      horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
      IconButton(onClick=shuffleAction){Icon(Icons.Default.Shuffle,t("عشوائي","Shuffle"),tint=if(shuffle)SkyDeep else Raspberry,modifier=Modifier.size(26.dp))}
      IconButton(onClick=prev){Icon(Icons.Default.SkipPrevious,t("السابق","Previous"),tint=Raspberry,modifier=Modifier.size(28.dp))}
      Spacer(Modifier.width(65.dp))
      IconButton(onClick=next){Icon(Icons.Default.SkipNext,t("التالي","Next"),tint=Raspberry,modifier=Modifier.size(28.dp))}
      IconButton(onClick=repeatAction){Icon(if(repeat==2)Icons.Default.RepeatOne else Icons.Default.Repeat,t("تكرار","Repeat"),tint=if(repeat!=0)SkyDeep else Raspberry,modifier=Modifier.size(26.dp))}
     }
     Box(Modifier.size(66.dp).shadow(7.dp,CircleShape).clip(CircleShape)
      .background(Brush.verticalGradient(listOf(Color(0xFF9EEAFF),SkyBlue,Color(0xFF1497C6))))
      .border(1.5.dp,Color(0xFFD4F7FF),CircleShape).clickable(onClick=toggle),contentAlignment=Alignment.Center){
      Icon(if(playing)Icons.Default.Pause else Icons.Default.PlayArrow,t("تشغيل أو إيقاف","Play or pause"),tint=Color.White,modifier=Modifier.size(34.dp))
     }
    }
   }
   Spacer(Modifier.height(gap))
   Row(Modifier.fillMaxWidth().padding(horizontal=18.dp),horizontalArrangement=Arrangement.SpaceAround,verticalAlignment=Alignment.CenterVertically){
    SkyUtility(Icons.Default.QueueMusic,t("قائمة التشغيل","Queue"),queue)
    SkyUtility(Icons.Default.Bedtime,t("مؤقت النوم","Sleep timer"),timer)
   }
   Spacer(Modifier.height(28.dp))
  }
 }
}

@Composable private fun SkyButton(icon:androidx.compose.ui.graphics.vector.ImageVector,label:String,pink:Boolean,onClick:()->Unit){
 val shape=RoundedCornerShape(13.dp)
 Box(Modifier.size(44.dp).shadow(4.dp,shape).clip(shape)
  .background(Brush.verticalGradient(if(pink)listOf(Color(0xFFFFF4F8),Color(0xFFF2BFD0))else listOf(Color.White,Color(0xFFCDE7F3))))
  .border(1.dp,Color.White,shape).clickable(onClick=onClick),contentAlignment=Alignment.Center){
  Icon(icon,label,tint=Raspberry,modifier=Modifier.size(25.dp))
 }
}

@Composable private fun SkyUtility(icon:androidx.compose.ui.graphics.vector.ImageVector,label:String,onClick:()->Unit){
 val shape=RoundedCornerShape(18.dp)
 Box(Modifier.width(78.dp).height(47.dp).shadow(5.dp,shape).clip(shape)
  .background(Brush.verticalGradient(listOf(Color(0xFFE5F9FF),Color(0xFF9DDCF4))))
  .border(1.dp,Color.White.copy(alpha=.9f),shape).clickable(onClick=onClick),contentAlignment=Alignment.Center){
  Icon(icon,label,tint=Color(0xFF134D68),modifier=Modifier.size(28.dp))
 }
}

// Beveled blocks and their fading reflection; the heights use captured audio samples.
@Composable private fun SkySpectrum(samples:ByteArray,playing:Boolean,modifier:Modifier){
 Canvas(modifier){
  val num=13
  val cols=6
  val step=size.width/num
  val blockWidth=step*.78f
  val gap=2.dp.toPx()
  val baseline=size.height*.78f
  val blockHeight=(baseline-gap*cols)/cols
  for(i in 0 until num){
   val start=i*samples.size/num
   val end=((i+1)*samples.size/num).coerceAtMost(samples.size)
   var peak=0f
   if(playing&&samples.isNotEmpty())for(j in start until end)peak=max(peak,abs((samples[j].toInt() and 255)-128)/128f)
   val count=if(playing&&samples.isNotEmpty())(peak*cols).roundToInt().coerceIn(1,cols)else 1
   val blue=i in 4..8
   val light=if(blue)Color(0xFF84E6FF)else Color(0xFFE571A0)
   val bright=if(blue)SkyBlue else Color(0xFFCA386A)
   val deep=if(blue)SkyDeep else Color(0xFF9E1A46)
   val x=i*step+(step-blockWidth)/2
   for(j in 0 until count){
    val y=baseline-(j+1)*(blockHeight+gap)
    val radius=CornerRadius(2.dp.toPx(),2.dp.toPx())
    drawRoundRect(Brush.verticalGradient(listOf(light,bright,deep),y,y+blockHeight),Offset(x,y),Size(blockWidth,blockHeight),radius)
    drawRoundRect(Color.White.copy(alpha=.32f),Offset(x+.7.dp.toPx(),y+.5.dp.toPx()),Size(blockWidth-1.4.dp.toPx(),1.dp.toPx()),radius)
    val reflectionY=baseline+j*(blockHeight+gap)
    if(reflectionY<size.height){
     val rh=min(blockHeight,size.height-reflectionY)
     drawRoundRect(Brush.verticalGradient(listOf(bright.copy(alpha=.22f/(j+1)),Color.Transparent),reflectionY,reflectionY+rh),Offset(x,reflectionY),Size(blockWidth,rh),radius)
    }
   }
  }
 }
}

@Composable private fun FloatingPlayer(song:Song?,playing:Boolean,pos:Long,duration:Long,samples:ByteArray,wave:Int,style:Int,dark:Boolean,ar:Boolean,favorite:Boolean,shuffle:Boolean,repeat:Int,modifier:Modifier,back:()->Unit,settings:()->Unit,queue:()->Unit,fav:()->Unit,toggle:()->Unit,prev:()->Unit,next:()->Unit,shuffleAction:()->Unit,repeatAction:()->Unit,seek:(Float)->Unit,timer:()->Unit,waves:()->Unit){
 if(style==0){
  SkyPlayer(song,playing,pos,duration,samples,wave,dark,ar,favorite,shuffle,repeat,modifier,back,settings,queue,fav,toggle,prev,next,shuffleAction,repeatAction,seek,timer,waves)
  return
 }
 fun t(a:String,b:String)=if(ar)a else b
 val ink=if(dark)Color(0xFFFFE9E0)else Color(0xFF30212B)
 val panel=if(dark)Color(0xFF423038)else Color(0xFFFFF8F4)
 val bg=if(dark)listOf(Color(0xFF38232C),Color(0xFF21191D))else listOf(Color(0xFFFFE4D8),Color(0xFFFFF9F3),Color(0xFFFFE5EB))
 val motion=rememberInfiniteTransition(label="cover")
 val float by motion.animateFloat(-5f,5f,infiniteRepeatable(tween(1800,easing=FastOutSlowInEasing),RepeatMode.Reverse),label="float")
 Column(modifier.fillMaxSize().background(Brush.verticalGradient(bg)).verticalScroll(rememberScrollState()).padding(horizontal=20.dp,vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally){
 Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){IconButton(onClick=back){Icon(Icons.Default.KeyboardArrowDown,t("رجوع","Back"),tint=ink)};Text(t("المشغل","Now playing"),Modifier.weight(1f),fontWeight=FontWeight.SemiBold,textAlign=androidx.compose.ui.text.style.TextAlign.Center,color=ink);IconButton(onClick=settings){Icon(Icons.Default.MoreVert,t("تخصيص","Customize"),tint=ink)}}
 Box(Modifier.fillMaxWidth().height(282.dp),contentAlignment=Alignment.Center){
 Canvas(Modifier.fillMaxSize()){val path=Path();path.moveTo(0f,size.height*.43f);path.cubicTo(size.width*.25f,size.height*.12f,size.width*.70f,size.height*.82f,size.width,size.height*.38f);path.lineTo(size.width,size.height*.63f);path.cubicTo(size.width*.65f,size.height*.95f,size.width*.25f,size.height*.25f,0f,size.height*.67f);path.close();drawPath(path,Brush.horizontalGradient(listOf(Pink.copy(alpha=.24f),Peach.copy(alpha=.12f),Orange.copy(alpha=.24f))))}
 Box(Modifier.align(Alignment.BottomCenter).padding(bottom=17.dp).width(158.dp).height(17.dp).background(Brush.radialGradient(listOf(Pink.copy(alpha=.28f),Color.Transparent)),CircleShape))
 val shape=if(style==1||style==3)CircleShape else RoundedCornerShape(40.dp)
 Box(Modifier.offset(y=if(playing)float.dp else 0.dp).graphicsLayer{rotationZ=if(style==0)-6f else 0f}.size(208.dp).shadow(16.dp,shape).background(Brush.linearGradient(listOf(Color(0xFFFFB18B),Pink,Color(0xFFD95B35))),shape).padding(bottom=10.dp,end=7.dp),contentAlignment=Alignment.Center){
 Box(Modifier.fillMaxSize().padding(9.dp).background(Brush.linearGradient(listOf(Color(0xFFFFE5D1),Peach,Orange)),shape).padding(8.dp).clip(shape),contentAlignment=Alignment.Center){if(song!=null)SongArt(song,174.dp)else Icon(Icons.Default.MusicNote,null,tint=Color.White,modifier=Modifier.size(88.dp))}}
 }
 Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){PlayerKey(Icons.Default.Favorite,t("المفضلة","Favorite"),panel,if(favorite)Pink else ink,fav);Column(Modifier.weight(1f).padding(horizontal=8.dp),horizontalAlignment=Alignment.CenterHorizontally){Text(song?.title?:t("اختر أغنية","Choose a song"),fontSize=23.sp,fontWeight=FontWeight.Bold,color=ink,maxLines=2,overflow=TextOverflow.Ellipsis,textAlign=androidx.compose.ui.text.style.TextAlign.Center);Text(song?.artist.orEmpty(),fontSize=14.sp,color=ink.copy(alpha=.65f),maxLines=1)};PlayerKey(Icons.Default.QueueMusic,t("القائمة","Queue"),panel,Orange,queue)}
 Spacer(Modifier.height(16.dp))
 if(wave==0){Canvas(Modifier.fillMaxWidth().height(70.dp)){val count=40;val step=size.width/count;for(i in 0 until count){val a=if(samples.isEmpty()) .04f else {val j=(i*samples.size/count).coerceAtMost(samples.lastIndex);(abs((samples[j].toInt() and 255)-128)/128f).coerceIn(.04f,1f)};val h=(a*size.height).coerceAtLeast(3.dp.toPx());drawRect(lerp(Orange,Pink,i.toFloat()/count),Offset(i*step,size.height-h),Size(step*.65f,h))}}}else WaveView(samples,wave,Orange)
 CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){Slider(value=if(duration>0)(pos.toFloat()/duration).coerceIn(0f,1f)else 0f,onValueChange=seek,enabled=duration>0,colors=SliderDefaults.colors(thumbColor=Pink,activeTrackColor=Orange,inactiveTrackColor=Peach.copy(alpha=.4f)));Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(time(pos),color=ink,fontSize=12.sp);Text(time(duration),color=ink,fontSize=12.sp)}
 Spacer(Modifier.height(16.dp));Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){PlayerKey(Icons.Default.Shuffle,t("عشوائي","Shuffle"),panel,if(shuffle)Pink else ink,shuffleAction);PlayerKey(Icons.Default.SkipPrevious,t("السابق","Previous"),panel,ink,prev);Box(Modifier.size(72.dp).shadow(9.dp,CircleShape).clip(CircleShape).background(Brush.verticalGradient(listOf(Orange,Pink))).clickable(onClick=toggle),contentAlignment=Alignment.Center){Icon(if(playing)Icons.Default.Pause else Icons.Default.PlayArrow,t("تشغيل أو إيقاف","Play or pause"),tint=Color.White,modifier=Modifier.size(36.dp))};PlayerKey(Icons.Default.SkipNext,t("التالي","Next"),panel,ink,next);PlayerKey(if(repeat==2)Icons.Default.RepeatOne else Icons.Default.Repeat,t("تكرار","Repeat"),panel,if(repeat!=0)Pink else ink,repeatAction)}}
 Spacer(Modifier.height(24.dp));Row(Modifier.fillMaxWidth().shadow(5.dp,RoundedCornerShape(28.dp)).background(panel,RoundedCornerShape(28.dp)).padding(vertical=12.dp),horizontalArrangement=Arrangement.SpaceEvenly){val icons=listOf(Icons.Default.QueueMusic,Icons.Default.Favorite,Icons.Default.GraphicEq,Icons.Default.Timer,Icons.Default.Settings);val labels=listOf(t("القائمة","Queue"),t("المفضلة","Favorite"),t("الموجات","Waves"),t("المؤقت","Timer"),t("تخصيص","Style"));val actions=listOf(queue,fav,waves,timer,settings);icons.forEachIndexed{i,icon->Column(Modifier.weight(1f).clickable(onClick=actions[i]),horizontalAlignment=Alignment.CenterHorizontally){Icon(icon,labels[i],tint=Orange);Text(labels[i],fontSize=10.sp,color=ink,maxLines=1)}}};Spacer(Modifier.height(16.dp))
 }
}
@Composable private fun PlayerKey(icon:androidx.compose.ui.graphics.vector.ImageVector,label:String,panel:Color,tint:Color,action:()->Unit){Box(Modifier.size(46.dp).shadow(4.dp,CircleShape).clip(CircleShape).background(panel).clickable(onClick=action),contentAlignment=Alignment.Center){Icon(icon,label,tint=tint,modifier=Modifier.size(23.dp))}}
