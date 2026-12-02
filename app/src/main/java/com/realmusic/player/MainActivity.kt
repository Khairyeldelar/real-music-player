package com.realmusic.player

import android.Manifest
import android.os.Bundle
import android.os.Build
import android.content.ComponentName
import android.content.ContentUris
import android.provider.MediaStore
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Home as OutlineHome
import androidx.compose.material.icons.outlined.Settings as OutlineSettings
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.media3.common.*
import androidx.media3.session.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlin.math.*
import org.json.JSONObject
import org.json.JSONArray

data class Song(val id: Long,val title:String,val artist:String,val album:String,val folder:String,val duration:Long,val dateAdded:Long=0L) {
 fun item()=MediaItem.Builder().setMediaId(id.toString()).setUri(ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,id)).setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album).build()).build()
}
class MainActivity: ComponentActivity() {
 private var songs by mutableStateOf(listOf<Song>())
 private var controller by mutableStateOf<MediaController?>(null)
 private val permission=registerForActivityResult(ActivityResultContracts.RequestPermission()){ if(it) scan() }
 private lateinit var future: com.google.common.util.concurrent.ListenableFuture<MediaController>
 override fun onCreate(savedInstanceState:Bundle?) { super.onCreate(savedInstanceState)
  future=MediaController.Builder(this,SessionToken(this,ComponentName(this,PlaybackService::class.java))).buildAsync()
  future.addListener({runCatching{controller=future.get()}},mainExecutor)
  setContent { MusicApp(songs,controller,{requestLibrary()}) }
  requestLibrary()
 }
 private fun requestLibrary(){val p=if(Build.VERSION.SDK_INT>=33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE; if(checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED) scan() else permission.launch(p)}
 private fun scan(){ val result=mutableListOf<Song>(); val columns=arrayOf("_id","title","artist","album","_data","duration","date_added"); runCatching { contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,columns,"duration > 0",null,"title ASC")?.use { c->while(c.moveToNext()) result.add(Song(c.getLong(0),c.getString(1)?:"Unknown",c.getString(2)?:"Unknown",c.getString(3)?:"Unknown",c.getString(4)?.substringBeforeLast('/')?.substringAfterLast('/')?:"Music",c.getLong(5),c.getLong(6))) } }; songs=result }
 override fun onDestroy(){MediaController.releaseFuture(future);super.onDestroy()}
}
private val accents=listOf(Color(0xFF00CFFF),Color(0xFFB65CFF),Color(0xFFFFB340),Color(0xFFFF4F93))
private val allLibraryTabs=listOf("songs","artist","album","folder","favorites")
private fun libraryTabLabel(tab:String,ar:Boolean)=when(tab){
 "songs"->if(ar)"الأغاني"else "Songs"
 "artist"->if(ar)"الفنانون"else "Artists"
 "album"->if(ar)"الألبومات"else "Albums"
 "folder"->if(ar)"المجلدات"else "Folders"
 else->if(ar)"المفضلة"else "Favorites"
}
private fun time(ms:Long)="%d:%02d".format(ms.coerceAtLeast(0)/60000,ms.coerceAtLeast(0)/1000%60)
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun MusicApp(songs:List<Song>,player:MediaController?,scan:()->Unit){
 val ctx=LocalContext.current; val prefs=remember{ctx.getSharedPreferences("music",0)}
 var dark by remember{mutableStateOf(prefs.getBoolean("dark",false))}; var arabic by remember{mutableStateOf(prefs.getBoolean("ar",true))}
 fun tr(a:String,b:String)=if(arabic)a else b
 var style by remember{mutableIntStateOf(prefs.getInt("style",0))}; var wave by remember{mutableIntStateOf(prefs.getInt("wave",0))}
 var page by remember{mutableStateOf("home")}; var query by remember{mutableStateOf("")}; var group by remember{mutableStateOf("")}; var groupType by remember{mutableStateOf("")}
 var closingPlayerTo by remember{mutableStateOf<String?>(null)}
 var playerDrag by remember{mutableFloatStateOf(0f)}
 var returningPlayer by remember{mutableStateOf(false)}
 var playerDragging by remember{mutableStateOf(false)}
 var openingPlayer by remember{mutableStateOf(false)}
 var openingSettle by remember{mutableIntStateOf(0)}
 var miniHidden by remember{mutableStateOf(false)}
 var miniDismiss by remember{mutableFloatStateOf(0f)}
 var miniSettle by remember{mutableIntStateOf(0)}
 val miniTravel=with(LocalDensity.current){45.dp.toPx()}
 val miniThreshold=with(LocalDensity.current){28.dp.toPx()}
 val dragThresholdPx=with(LocalDensity.current){42.dp.toPx()}
 val screenHeight=LocalConfiguration.current.screenHeightDp
 val openingDistance=with(LocalDensity.current){(screenHeight-76).coerceAtLeast(240).dp.toPx()}
 fun navigate(destination:String){
  if(closingPlayerTo!=null||openingPlayer)return
  if(page=="player"){
   returningPlayer=false
   playerDragging=false
   closingPlayerTo=if(destination=="player")"home"else destination
  }else{
   playerDrag=0f
   page=destination
  }
 }
 fun goBack(){navigate(when(page){
  "privacy","disclaimer","about","developer"->"settings"
  "queue","most_played","recently_added"->"lists"
  "group"->if(groupType=="lists")"lists"else "home"
  else->"home"
 })}
 BackHandler(enabled=page!="home"||openingPlayer){if(openingPlayer)openingSettle=-1 else goBack()}
 // Compose only redraws the player layer while dragging; no delayed tween
 // follows the finger. Animate only the release or back action.
 LaunchedEffect(closingPlayerTo,returningPlayer){
  val target=closingPlayerTo
  if(target!=null){
   animate(initialValue=playerDrag,targetValue=1f,
    animationSpec=tween(150,easing=LinearOutSlowInEasing)){value,_->playerDrag=value}
   page=target
   playerDrag=0f
   closingPlayerTo=null
  }else if(returningPlayer){
   animate(initialValue=playerDrag,targetValue=0f,
    animationSpec=tween(110,easing=FastOutSlowInEasing)){value,_->playerDrag=value}
   returningPlayer=false
  }
 }
 // Opening uses the same collapse fraction in reverse. Keep the source
 // page and floating controls composed until the finger releases.
 LaunchedEffect(openingSettle){
  if(openingSettle!=0){
   val shouldOpen=openingSettle==1
   animate(initialValue=playerDrag,targetValue=if(shouldOpen)0f else 1f,
    animationSpec=tween(if(shouldOpen)160 else 110,easing=LinearOutSlowInEasing)){value,_->playerDrag=value}
   if(shouldOpen)page="player"
   openingPlayer=false
   openingSettle=0
   playerDrag=0f
  }
 }
 // The pointer listener lives on the stationary viewport, NOT on the
 // scaled cassette. Finger coordinates therefore never move with the image.
 val dismissGesture=Modifier.pointerInput(page,dragThresholdPx){
  if(page=="player")awaitEachGesture{
   val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
   if(down.position.y>size.height*.65f || closingPlayerTo!=null)return@awaitEachGesture
   val distance=size.height.toFloat().coerceAtLeast(1f)
   val slop=viewConfiguration.touchSlop
   var claimed=false
   try{
    while(true){
     val event=awaitPointerEvent(PointerEventPass.Initial)
     if(closingPlayerTo!=null)break
     val change=event.changes.firstOrNull{it.id==down.id}?:break
     if(!change.pressed){
      if(claimed){
       change.consume()
       playerDragging=false
       if(playerDrag*distance>=dragThresholdPx)navigate("home")else returningPlayer=true
      }
      break
     }
     val delta=change.position-down.position
     if(!claimed){
      if(delta.y< -slop || abs(delta.x)>slop && abs(delta.x)>abs(delta.y))break
      if(delta.y>slop && delta.y>abs(delta.x)){
       claimed=true
       returningPlayer=false
       playerDragging=true
      }
     }
     if(claimed){
      change.consume()
      playerDrag=(delta.y/distance).coerceIn(0f,1f)
     }
    }
   }finally{
    if(playerDragging){
     playerDragging=false
     if(closingPlayerTo==null)returningPlayer=true
    }
   }
  }
 }
 var tabOrder by remember{mutableStateOf((prefs.getString("library_tabs_order","")!!.split(",").filter{it in allLibraryTabs}+allLibraryTabs).distinct())}
 var hiddenTabs by remember{mutableStateOf(prefs.getStringSet("library_tabs_hidden",setOf("favorites"))!!.toSet().filter{it in allLibraryTabs}.toSet().let{if(it.size==allLibraryTabs.size)it-"songs"else it})}
 val visibleTabs=tabOrder.filterNot{it in hiddenTabs}
 var libraryTab by remember{mutableStateOf(visibleTabs.first())}
 var librarySort by remember{mutableIntStateOf(prefs.getInt("library_sort",0).coerceIn(0,5))}
 fun updateTabs(order:List<String>,hidden:Set<String>){
  if(order.none{it !in hidden})return
  tabOrder=order;hiddenTabs=hidden
  if(libraryTab in hidden)libraryTab=order.first{it !in hidden}
  prefs.edit().putString("library_tabs_order",order.joinToString(",")).putStringSet("library_tabs_hidden",hidden).apply()
 }
 LaunchedEffect(dark,page){
  (ctx as? android.app.Activity)?.window?.let{window->
   androidx.core.view.WindowCompat.getInsetsController(window,window.decorView).apply{
    isAppearanceLightStatusBars=!dark&&page!="settings"
    isAppearanceLightNavigationBars=!dark
   }
  }
 }
 var fav by remember{mutableStateOf(prefs.getStringSet("fav",emptySet())!!.toSet())}
 var lists by remember{mutableStateOf(runCatching{val j=JSONObject(prefs.getString("lists","{}")!!);j.keys().asSequence().associateWith{k->val a=j.getJSONArray(k);(0 until a.length()).map{a.getString(it)} }}.getOrDefault(emptyMap()))}
 fun saveLists(){val j=JSONObject();lists.forEach{(k,v)->j.put(k,JSONArray(v))};prefs.edit().putString("lists",j.toString()).apply()}
 var current by remember{mutableStateOf<Song?>(null)}; var playing by remember{mutableStateOf(false)}; var pos by remember{mutableLongStateOf(0)}; var duration by remember{mutableLongStateOf(0)}; var queue by remember{mutableStateOf(listOf<Song>())}; val sleep by PlaybackSleepTimer.deadline.collectAsState()
 var playRequested by remember{mutableStateOf(false)}
 val canHideMini=!playing&&!playRequested
 LaunchedEffect(page,playing,playRequested){
  if(page=="player"||playing||playRequested){
   miniHidden=false;miniSettle=0;miniDismiss=0f
  }
 }
 LaunchedEffect(miniSettle){
  if(miniSettle!=0){
   val hide=miniSettle==1&&canHideMini
   animate(initialValue=miniDismiss,targetValue=if(hide)1f else 0f,
    animationSpec=tween(125,easing=LinearOutSlowInEasing)){value,_->miniDismiss=value}
   if(hide&&player?.isPlaying!=true&&player?.playWhenReady!=true)miniHidden=true
   miniDismiss=0f;miniSettle=0
  }
 }
 val miniSwipeGesture=Modifier.pointerInput(page,openingDistance,dragThresholdPx,canHideMini,player){
  if(page!="player")awaitEachGesture{
   val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
   if(openingPlayer||closingPlayerTo!=null||miniSettle!=0)return@awaitEachGesture
   val slop=viewConfiguration.touchSlop
   var claimed=false
   var dismiss=false
   try{
    while(true){
     val event=awaitPointerEvent(PointerEventPass.Initial)
     if(openingSettle!=0||miniSettle!=0)break
     val change=event.changes.firstOrNull{it.id==down.id}?:break
     if(!change.pressed){
      if(claimed){
       change.consume()
       if(dismiss)miniSettle=if(miniDismiss*miniTravel>=miniThreshold)1 else -1
       else openingSettle=if((1f-playerDrag)*openingDistance>=dragThresholdPx)1 else -1
      }
      break
     }
     val delta=change.position-down.position
     if(!claimed){
      if(abs(delta.x)>slop&&abs(delta.x)>abs(delta.y))break
      if(delta.y>slop&&delta.y>abs(delta.x)){
       if(!canHideMini||player?.playWhenReady==true||player?.isPlaying==true)break
       claimed=true;dismiss=true
      }
      if(delta.y< -slop && -delta.y>abs(delta.x)){
       claimed=true
       playerDrag=1f
       openingPlayer=true
      }
     }
     if(claimed){
      change.consume()
      if(dismiss)miniDismiss=(delta.y/miniTravel).coerceIn(0f,1f)
      else playerDrag=(1f+delta.y/openingDistance).coerceIn(0f,1f)
     }
    }
   }finally{
    if(claimed&&openingPlayer&&openingSettle==0)openingSettle=-1
    if(dismiss&&miniSettle==0&&miniDismiss>0f)miniSettle=-1
   }
  }
 }
 var shuffleEnabled by remember{mutableStateOf(false)}
 var repeatMode by remember{mutableIntStateOf(Player.REPEAT_MODE_OFF)}
 var dialog by remember{mutableStateOf("")}; var name by remember{mutableStateOf("")}; var selected by remember{mutableStateOf<Song?>(null)}
 var ringtonePending by remember{mutableStateOf<Song?>(null)}
 val ringtonePermissionLauncher=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){
  val song=ringtonePending
  ringtonePending=null
  if(song!=null){
   if(android.provider.Settings.System.canWrite(ctx))applySongRingtone(ctx,song,arabic)
   else android.widget.Toast.makeText(ctx,tr("لم يتم منح إذن تغيير نغمة الرنين","Ringtone permission was not granted"),android.widget.Toast.LENGTH_SHORT).show()
  }
 }
 var visual by remember{mutableStateOf(prefs.getBoolean("live_spectrum_v2",true))}
 val songIndex=remember(songs){songs.associateBy{it.id.toString()}}
 LaunchedEffect(ctx){PlayHistory.initialize(ctx.applicationContext)}
 val playCounts by PlayHistory.counts.collectAsState()
 val mostPlayed=remember(songs,playCounts){
  songs.filter{(playCounts[it.id.toString()]?:0)>0}.sortedWith(compareByDescending<Song>{playCounts[it.id.toString()]?:0}.thenByDescending{it.dateAdded})
 }
 val recentlyAdded=remember(songs){
  songs.sortedWith(compareByDescending<Song>{it.dateAdded}.thenByDescending{it.id}).take(50)
 }
 // Only the clock needs polling. A playlist is rebuilt on timeline changes,
 // rather than scanning every local song for every queue entry four times/s.
 LaunchedEffect(player){
  while(true){
   if(player!=null){
    if(page=="player"&&!playerDragging&&closingPlayerTo==null&&!returningPlayer){
     pos=player.currentPosition
     duration=player.duration.coerceAtLeast(0)
    }
   }
   delay(250)
  }
 }
 fun toggleShuffle(){
  val p=player?:return
  if(!p.isCommandAvailable(Player.COMMAND_SET_SHUFFLE_MODE))return
  val enabled=!p.shuffleModeEnabled
  p.shuffleModeEnabled=enabled
  shuffleEnabled=enabled
  android.widget.Toast.makeText(ctx,if(enabled)tr("تم تفعيل التشغيل العشوائي","Shuffle enabled")else tr("تم إيقاف التشغيل العشوائي","Shuffle off"),android.widget.Toast.LENGTH_SHORT).show()
 }
 fun cycleRepeat(){
  val p=player?:return
  if(!p.isCommandAvailable(Player.COMMAND_SET_REPEAT_MODE))return
  val next=when(p.repeatMode){Player.REPEAT_MODE_OFF->Player.REPEAT_MODE_ALL;Player.REPEAT_MODE_ALL->Player.REPEAT_MODE_ONE;else->Player.REPEAT_MODE_OFF}
  p.repeatMode=next
  repeatMode=next
  val message=when(next){Player.REPEAT_MODE_ONE->tr("تكرار الأغنية الحالية","Repeat current song");Player.REPEAT_MODE_ALL->tr("تكرار قائمة التشغيل","Repeat playlist");else->tr("إيقاف التكرار","Repeat off")}
  android.widget.Toast.makeText(ctx,message,android.widget.Toast.LENGTH_SHORT).show()
 }
 fun resumePlayback(){
  val p=player?:return
  if(p.mediaItemCount==0)return
  if(p.playbackState==Player.STATE_ENDED)p.seekToDefaultPosition()
  if(p.playbackState==Player.STATE_IDLE)p.prepare()
  p.play()
 }
 fun play(s:Song,items:List<Song>){
  val p=player
  if(p==null){
   android.widget.Toast.makeText(ctx,tr("المشغل لسه بيجهز، حاول مرة تانية","Player is connecting, please try again"),android.widget.Toast.LENGTH_SHORT).show()
   return
  }
  val tracks=if(items.any{it.id==s.id})items else listOf(s)
  p.setMediaItems(tracks.map{it.item()},tracks.indexOfFirst{it.id==s.id}.coerceAtLeast(0),0)
  p.prepare()
  p.play()
  page="player"
 }
 DisposableEffect(player,arabic,songIndex){
  fun syncCurrent(){
   current=player?.currentMediaItem?.mediaId?.let{songIndex[it]}
   playing=player?.isPlaying==true
   playRequested=player?.playWhenReady==true
   shuffleEnabled=player?.shuffleModeEnabled==true
   repeatMode=player?.repeatMode?:Player.REPEAT_MODE_OFF
   pos=player?.currentPosition?:0L
   duration=(player?.duration?:0L).coerceAtLeast(0L)
  }
  fun syncQueue(){
   queue=if(player==null)emptyList()else (0 until player.mediaItemCount).mapNotNull{i->songIndex[player.getMediaItemAt(i).mediaId]}
  }
  val listener=object:Player.Listener{
   override fun onTimelineChanged(timeline:Timeline,reason:Int){syncQueue();syncCurrent()}
   override fun onMediaItemTransition(mediaItem:MediaItem?,reason:Int){syncCurrent()}
   override fun onPlaybackStateChanged(playbackState:Int){syncCurrent()}
   override fun onIsPlayingChanged(isPlaying:Boolean){playing=isPlaying}
   override fun onPlayWhenReadyChanged(playWhenReady:Boolean,reason:Int){playRequested=playWhenReady}
   override fun onShuffleModeEnabledChanged(shuffleModeEnabled:Boolean){syncCurrent() }
   override fun onRepeatModeChanged(repeatMode:Int){syncCurrent()}
   override fun onPlayerError(error:PlaybackException){
    android.util.Log.e("RealMusicPlayer","Playback failed",error)
    android.widget.Toast.makeText(ctx,tr("تعذر تشغيل الملف، اضغط تشغيل للمحاولة مرة أخرى","Could not play this file. Tap play to retry")+" ("+error.errorCodeName+")",android.widget.Toast.LENGTH_LONG).show()
   }
  }
  player?.addListener(listener)
  syncQueue()
  syncCurrent()
  onDispose{player?.removeListener(listener)}
 }
 fun favorite(s:Song){val id=s.id.toString();fav=if(id in fav)fav-id else fav+id;prefs.edit().putStringSet("fav",fav).apply()}
 val accent=Raspberry;val bg=if(dark)Color(0xFF21191D) else Color(0xFFFAF7F4);val fg=if(dark)Color.White else Color(0xFF211B20)
 MaterialTheme(colorScheme=if(dark)darkColorScheme(primary=accent,background=bg,surface=Color(0xFF302329))else lightColorScheme(primary=accent,background=bg,surface=Color.White)){
 CompositionLocalProvider(LocalLayoutDirection provides if(arabic) LayoutDirection.Rtl else LayoutDirection.Ltr){
 Scaffold(containerColor=if(page=="player"&&style==0)if(dark)Color(0xFF21475D)else Color(0xFFB0E6F7)else bg,topBar={if(page=="settings") SettingsHero(arabic,dark) else if(page!="home"&&page!="player")TopAppBar(title={Text(when(page){"favorites"->tr("المفضلة","Favorites");"search"->tr("بحث","Search");"queue"->tr("قائمة التشغيل الحالية","Current queue");"most_played"->tr("الأكثر تشغيلًا","Most played");"recently_added"->tr("المضاف مؤخرًا","Recently added");"lists"->tr("قوائمي","My lists");"group"->group;"privacy"->tr("سياسة الخصوصية","Privacy policy");"disclaimer"->tr("إخلاء المسؤولية","Disclaimer");"about"->tr("لمحة عن التطبيق","About the app");"developer"->tr("مطور التطبيق","Developer");else->tr("مكتبتي","Library")},fontWeight=FontWeight.Bold)},navigationIcon={IconButton(onClick={goBack()}){Icon(if(arabic)Icons.Default.ArrowForward else Icons.Default.ArrowBack,tr("رجوع","Back"))}},actions={if(page !in setOf("privacy","disclaimer","about","developer"))IconButton(onClick={page="search"}){Icon(Icons.Default.Search,tr("بحث","Search"))}})},bottomBar={
 Column(Modifier.fillMaxWidth().navigationBarsPadding()){
  val activeDestination=when{
   page in setOf("privacy","disclaimer","about","developer")->"settings"
   page in setOf("queue","most_played","recently_added") || (page=="group"&&groupType=="lists")->"lists"
   page in listOf("songs","album","artist","folder","group","search")->"home"
   else->page
  }
  Design7Navigation(activeDestination,arabic,dark){destination->navigate(if(page=="player"&&destination=="lists")"queue"else destination)}
 }
 }){pad->
 val modifier=Modifier.padding(pad).fillMaxSize().padding(16.dp)
 @Composable fun SongMenu(song:Song,expanded:Boolean,dismiss:()->Unit){
  val id=song.id.toString()
  val isFavorite=id in fav
  fun followUp(target:String){selected=song;dismiss();dialog=target}
  AnchoredMusicMenu(expanded,dark,dismiss){
   ContextMusicRow(tr("مشاركة الأغنية","Share song"),Icons.Default.Share,dark){dismiss();shareLocalSong(ctx,song,arabic)}
   ContextMusicRow(if(isFavorite)tr("إزالة من المفضلة","Remove favorite")else tr("إضافة للمفضلة","Add to favorites"),if(isFavorite)Icons.Default.Favorite else Icons.Default.FavoriteBorder,dark){favorite(song);dismiss()}
   ContextMusicRow(tr("إضافة إلى قائمة","Add to playlist"),Icons.Default.PlaylistAdd,dark){followUp("choose_list")}
   ContextMusicRow(tr("تشغيل التالي","Play next"),Icons.Default.QueueMusic,dark){
    val p=player
    if(p!=null){
     if(p.mediaItemCount==0){p.pause();p.addMediaItem(song.item());p.prepare()}
     else p.addMediaItem((p.currentMediaItemIndex+1).coerceIn(0,p.mediaItemCount),song.item())
     android.widget.Toast.makeText(ctx,tr("تمت الإضافة للتشغيل التالي","Added to play next"),android.widget.Toast.LENGTH_SHORT).show()
    }
    dismiss()
   }
   ContextMusicRow(tr("ضبط كنغمة رنين","Set as ringtone"),Icons.Default.NotificationsActive,dark){followUp("ringtone")}
   ContextMusicRow(tr("معلومات الأغنية","Song details"),Icons.Default.Info,dark){followUp("song_info")}
   if(page=="group"&&groupType=="lists"&&id in lists[group].orEmpty()){
    ContextMusicRow(tr("إزالة من هذه القائمة","Remove from this playlist"),Icons.Default.DeleteOutline,dark){
     lists=lists+(group to lists[group].orEmpty().filterNot{it==id});saveLists();dismiss()
    }
   }
  }
 }
 @Composable fun Rows(tracks:List<Song>){
 if(tracks.isEmpty()){
  Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
   Text(if(page=="most_played")tr("استمع للأغاني لتظهر هنا","Play some songs to see them here")else tr("لا توجد أغاني في القائمة","No songs in this list"),color=fg.copy(alpha=.65f),fontSize=14.sp)
  }
  return
 }
 LazyColumn(Modifier.fillMaxSize()){items(tracks){s->Row(Modifier.fillMaxWidth().clickable{play(s,tracks)}.padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically){SongArt(s,48.dp);Column(Modifier.weight(1f).padding(horizontal=12.dp)){Text(s.title,maxLines=1,fontWeight=FontWeight.SemiBold);Text(s.artist+" • "+time(s.duration),fontSize=12.sp,color=fg.copy(alpha=.65f))};TextButton(onClick={favorite(s)}){Text(if(s.id.toString() in fav)"♥" else "♡")};SongOverflow(dark,arabic){expanded,dismiss->SongMenu(s,expanded,dismiss)}};HorizontalDivider(color=fg.copy(alpha=.08f))}}}
 // No separate cream strip behind the dock: continue the active page color.
 Box(Modifier.fillMaxSize().background(if(page=="player"&&style==0)if(dark)Color(0xFF193549)else Color(0xFF79C8DF)else bg)){
 when(if(page=="player")"home"else page){
 "home"->RaspberryHome(songs,current,playing,arabic,dark,Modifier.padding(pad).background(bg),visibleTabs,libraryTab,fav,librarySort,
  {libraryTab=it},{librarySort=it;prefs.edit().putInt("library_sort",it).apply()},
  {s,tracks->if(current?.id==s.id) page="player" else {play(s,tracks);page="home"}},
  {song,expanded,dismiss->SongMenu(song,expanded,dismiss)},{page="search"},
  scan,
  {g,type->group=g;groupType=type;page="group"})

 "songs","favorites","search","queue","most_played","recently_added","group"->Column(modifier){if(page=="search")BrandedSearchField(query,{query=it},arabic,dark);Rows(when(page){"favorites"->songs.filter{it.id.toString() in fav};"search"->songs.filter{it.title.contains(query,true)||it.artist.contains(query,true)};"queue"->queue;"most_played"->mostPlayed;"recently_added"->recentlyAdded;"group"->if(groupType=="lists")lists[group].orEmpty().mapNotNull{songIndex[it]}else songs.filter{when(groupType){"album"->it.album==group;"artist"->it.artist==group;else->it.folder==group}};else->songs})}
 "lists"->Box(Modifier.padding(pad).fillMaxSize()){
  Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start=16.dp,end=16.dp,top=12.dp,bottom=85.dp),verticalArrangement=Arrangement.spacedBy(13.dp)){
   SmartPlaylistCard(tr("قائمة التشغيل الحالية","Current queue"),tr("الأغاني الجاهزة للتشغيل","Tracks in your current queue"),queue.size,Icons.Default.QueueMusic,0,dark,arabic){page="queue"}
   SmartPlaylistCard(tr("الأكثر تشغيلًا","Most played"),tr("أغانيك التي تستمع إليها أكثر","Your most listened-to songs"),mostPlayed.size,Icons.Default.TrendingUp,1,dark,arabic){page="most_played"}
   SmartPlaylistCard(tr("المضاف مؤخرًا","Recently added"),tr("أحدث الأغاني المضافة لهاتفك","Your latest music additions"),recentlyAdded.size,Icons.Default.Schedule,2,dark,arabic){page="recently_added"}
   lists.entries.forEachIndexed{index,entry->
    SmartPlaylistCard(entry.key,tr("قائمة تشغيل مخصصة","Custom playlist"),entry.value.count{songIndex.containsKey(it)},Icons.Default.PlaylistPlay,index%3,dark,arabic){group=entry.key;groupType="lists";page="group"}
   }
  }
  val addShape=RoundedCornerShape(19.dp)
  Box(Modifier.align(if(arabic)Alignment.BottomEnd else Alignment.BottomStart).padding(16.dp)
   .size(54.dp).shadow(5.dp,addShape).clip(addShape)
   .background(Brush.verticalGradient(listOf(Color(0xFFF36A99),Color(0xFFC11953))))
   .border(1.3.dp,Color(0xFFFFBED2),addShape).clickable{name="";selected=null;dialog="new"},contentAlignment=Alignment.Center){
   Icon(Icons.Default.Add,tr("إضافة قائمة تشغيل","Add playlist"),tint=Color.White,modifier=Modifier.size(29.dp))
  }
 }
 "album","artist","folder"->Column(modifier){
  val groups=when(page){"album"->songs.map{it.album};"artist"->songs.map{it.artist};else->songs.map{it.folder}}.distinct().sorted()
  LazyColumn{items(groups){g->ListItem(headlineContent={Text(g)},leadingContent={Text("♫",color=accent)},modifier=Modifier.clickable{group=g;groupType=page;page="group"})}}
 }
 "settings"->SettingsPage(Modifier.padding(pad),if(current!=null&&!miniHidden)64.dp else 0.dp,arabic,dark,style,wave,visual,sleep,playing,tabOrder,hiddenTabs,{order,hidden->updateTabs(order,hidden)},
  {dark=it;prefs.edit().putBoolean("dark",it).apply()},{arabic=it;prefs.edit().putBoolean("ar",it).apply()},
  {style=it;prefs.edit().putInt("style",it).apply()},{wave=it;prefs.edit().putInt("wave",it).apply()},
  {visual=it;prefs.edit().putBoolean("live_spectrum_v2",it).apply()},scan,{dialog="timer"},{navigate(it)})
 "privacy","disclaimer","about","developer"->MusicInformationPage(page,arabic,dark,Modifier.padding(pad))
 }
 if(page=="player"||openingPlayer){
  val miniCenterInset=with(LocalDensity.current){27.dp.toPx()}
  val playerLayer=rememberGraphicsLayer()
  val freezeLayer=openingPlayer||playerDragging||closingPlayerTo!=null||returningPlayer
  Box(Modifier.padding(pad).fillMaxSize().then(dismissGesture)){
   Box(Modifier.fillMaxSize().graphicsLayer{
    val collapse=playerDrag.coerceIn(0f,1f)
    // Collapse toward the exact center of the floating transport overlay
    // rather than the fixed navigation button.
    transformOrigin=TransformOrigin(.5f,0f)
    val scale=1f-collapse
    scaleX=scale
    scaleY=scale
    translationY=(size.height-miniCenterInset)*collapse
   }.drawWithContent{
    // Record the player once and replay the same display list while swiping.
    if(!freezeLayer||playerLayer.size==IntSize.Zero){
     playerLayer.record{this@drawWithContent.drawContent()}
    }
    drawLayer(playerLayer)
   }){
   FloatingPlayer(current,playing,pos,duration,visual,wave,style,dark,arabic,current?.id?.toString()?.let{it in fav}==true,shuffleEnabled,repeatMode,Modifier.fillMaxSize(),{navigate("home")},{navigate("settings")},{navigate("queue")},{current?.let{favorite(it)}},{if(playing)player?.pause()else if(current!=null)resumePlayback()else if(songs.isNotEmpty())play(songs.first(),songs)else navigate("home")},{player?.seekToPreviousMediaItem()},{player?.seekToNextMediaItem()},{toggleShuffle()},{cycleRepeat()},{player?.seekTo((it*duration).toLong())},{dialog="timer"},{},{navigate("search")},openingPlayer||playerDragging||closingPlayerTo!=null||returningPlayer)
   }
  }
 }
 // Draw the mini transport over the actual scrolling page, not inside the
 // scaffold bottom bar. The dock's measured height never changes on collapse.
 // During the final portion of the same swipe it grows in at the exact target.
 if(current!=null&&(!miniHidden||page=="player")&&(page!="player"||playerDragging||closingPlayerTo!=null||returningPlayer)){
  Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
   .padding(bottom=pad.calculateBottomPadding()).zIndex(2f).graphicsLayer{
    val reveal=if(page=="player"||openingPlayer)((playerDrag-.70f)/.30f).coerceIn(0f,1f)else 1f
    alpha=reveal
    // Do not scale the touch coordinates while an upward gesture is active.
    scaleX=if(openingPlayer)1f else .72f+.28f*reveal
    scaleY=scaleX
   },contentAlignment=Alignment.Center){
   CompactMusicTransport(playing,arabic,
    previous={player?.seekToPreviousMediaItem()},
    toggle={if(playing)player?.pause()else resumePlayback()},
    next={player?.seekToNextMediaItem()},swipeGesture=miniSwipeGesture,dismissProgress={miniDismiss},dismissTravel=miniTravel)
  }
 }
 }
 }
 }
 when(dialog){
  "timer"->MusicSleepTimerDialog(arabic,dark,sleep,{dialog=""},{minutes->PlaybackSleepTimer.set(minutes);dialog=""},{PlaybackSleepTimer.cancel();dialog=""})
  "new","new_from_song"->{
   val entered=name.trim()
   val duplicate=entered.isNotEmpty()&&lists.keys.any{it.equals(entered,true)}
   MusicSettingsDialog(tr("إضافة قائمة تشغيل","New playlist"),Icons.Default.PlaylistAdd,arabic,dark,{dialog=""}){
    Text(tr("اكتب اسم القائمة الجديدة.","Enter a name for your new playlist."),color=fg,fontSize=13.sp,modifier=Modifier.padding(bottom=9.dp))
    OutlinedTextField(value=name,onValueChange={name=it.take(80)},singleLine=true,isError=duplicate,label={Text(tr("اسم القائمة","Playlist name"))},
     modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(19.dp))
    if(duplicate)Text(tr("هذا الاسم موجود بالفعل","That name already exists"),fontSize=12.sp,color=Raspberry,modifier=Modifier.padding(top=4.dp))
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)){
     MusicDialogButton(tr("إلغاء","Cancel"),Modifier.weight(1f),false,dark){dialog=""}
     MusicDialogButton(tr("إنشاء","Create"),Modifier.weight(1f),true,dark){
      if(entered.isNotBlank()&&!duplicate){
       val addSong=if(dialog=="new_from_song")selected?.id?.toString()else null
       lists=lists+(entered to listOfNotNull(addSong))
       saveLists();dialog=""
       android.widget.Toast.makeText(ctx,tr("تم إنشاء القائمة","Playlist created"),android.widget.Toast.LENGTH_SHORT).show()
      }else android.widget.Toast.makeText(ctx,tr("اختر اسمًا جديدًا للقائمة","Choose a new playlist name"),android.widget.Toast.LENGTH_SHORT).show()
     }
    }
   }
  }
  "choose_list"->selected?.let{song->
   val id=song.id.toString()
   MusicSettingsDialog(tr("إضافة إلى قائمة تشغيل","Add to playlist"),Icons.Default.PlaylistAdd,arabic,dark,{dialog=""},compact=true){
    Text(tr("اختر القائمة التي تريد إضافة الأغنية إليها.","Choose a playlist for this song."),fontSize=13.sp,color=fg,modifier=Modifier.padding(bottom=11.dp))
    if(lists.isEmpty())Text(tr("لا توجد قوائم مخصصة بعد.","No custom playlists yet."),fontSize=13.sp,color=fg.copy(alpha=.65f),modifier=Modifier.padding(bottom=10.dp))
    else Column(Modifier.heightIn(max=290.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
     lists.keys.forEach{key->
      MusicActionRow(key,Icons.Default.PlaylistPlay,id in lists[key].orEmpty(),dark){
       lists=lists+(key to (lists[key].orEmpty()+id).distinct());saveLists();dialog=""
       android.widget.Toast.makeText(ctx,tr("تمت إضافة الأغنية إلى القائمة","Song added to playlist"),android.widget.Toast.LENGTH_SHORT).show()
      }
     }
    }
    Spacer(Modifier.height(13.dp))
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
     MusicDialogButton(tr("إلغاء","Cancel"),Modifier.weight(1f),false,dark){dialog=""}
     MusicDialogButton(tr("قائمة جديدة +","New playlist +"),Modifier.weight(1f),true,dark){name="";dialog="new_from_song"}
    }
   }
  }
  "song_info"->selected?.let{song->
   MusicSettingsDialog(tr("معلومات الأغنية","Song details"),Icons.Default.Info,arabic,dark,{dialog=""}){
    listOf(tr("الاسم","Title") to song.title,tr("الفنان","Artist") to song.artist,tr("الألبوم","Album") to song.album,tr("المجلد","Folder") to song.folder,tr("المدة","Duration") to time(song.duration)).forEach{(label,value)->
     Text(label,fontSize=12.sp,color=fg.copy(alpha=.65f))
     Text(value,fontSize=14.sp,fontWeight=FontWeight.SemiBold,color=fg,modifier=Modifier.padding(bottom=8.dp))
    }
    MusicDialogButton(tr("تم","Done"),Modifier.fillMaxWidth(),true,dark){dialog=""}
   }
  }
  "ringtone"->selected?.let{song->
   val canWrite=android.provider.Settings.System.canWrite(ctx)
   MusicSettingsDialog(tr("ضبط كنغمة رنين","Set as ringtone"),Icons.Default.NotificationsActive,arabic,dark,{dialog=""}){
    Text(song.title,fontSize=16.sp,fontWeight=FontWeight.Bold,color=fg,maxLines=2,overflow=TextOverflow.Ellipsis)
    Spacer(Modifier.height(8.dp))
    Text(if(canWrite)tr("ستصبح هذه الأغنية نغمة رنين الهاتف.","This song will become your phone ringtone.")else tr("سيطلب Android إذن تعديل إعدادات النظام لتغيير نغمة الرنين فقط.","Android requires permission to modify system settings to set the ringtone."),fontSize=13.sp,color=fg)
    Spacer(Modifier.height(15.dp))
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
     MusicDialogButton(tr("إلغاء","Cancel"),Modifier.weight(1f),false,dark){dialog=""}
     MusicDialogButton(if(canWrite)tr("ضبط","Set ringtone")else tr("السماح","Allow"),Modifier.weight(1f),true,dark){
      dialog=""
      if(android.provider.Settings.System.canWrite(ctx))applySongRingtone(ctx,song,arabic)
      else {
       ringtonePending=song
       runCatching{ringtonePermissionLauncher.launch(android.content.Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS,android.net.Uri.parse("package:"+ctx.packageName)))}
        .onFailure{ringtonePending=null;android.widget.Toast.makeText(ctx,tr("تعذر فتح إذن النظام","Unable to open system permission"),android.widget.Toast.LENGTH_SHORT).show()}
      }
     }
    }
   }
  }
  else->Unit
 }
 }
}

private fun shareLocalSong(context:android.content.Context,song:Song,ar:Boolean){
 val uri=ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,song.id)
 runCatching{
  val intent=android.content.Intent(android.content.Intent.ACTION_SEND).apply{
   type=context.contentResolver.getType(uri)?:"audio/*"
   putExtra(android.content.Intent.EXTRA_STREAM,uri)
   clipData=android.content.ClipData.newUri(context.contentResolver,song.title,uri)
   addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
  }
  context.startActivity(android.content.Intent.createChooser(intent,if(ar)"مشاركة الأغنية"else "Share song"))
 }.onFailure{android.widget.Toast.makeText(context,if(ar)"تعذرت مشاركة الأغنية"else "Unable to share this song",android.widget.Toast.LENGTH_SHORT).show()}
}

private fun applySongRingtone(context:android.content.Context,song:Song,ar:Boolean){
 val uri=ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,song.id)
 val success=runCatching{
  check(android.provider.Settings.System.canWrite(context))
  android.media.RingtoneManager.setActualDefaultRingtoneUri(context,android.media.RingtoneManager.TYPE_RINGTONE,uri)
 }.isSuccess
 android.widget.Toast.makeText(context,if(success){if(ar)"تم ضبط نغمة الرنين"else "Ringtone set"}else{if(ar)"تعذر ضبط نغمة الرنين"else "Unable to set ringtone"},android.widget.Toast.LENGTH_SHORT).show()
}

// Approved search design 2: the same two-tone flowing S seam as the
// compact music transport, with a native editable input and clear control.
@Composable private fun BrandedSearchField(value:String,onValueChange:(String)->Unit,ar:Boolean,dark:Boolean){
 val shape=RoundedCornerShape(29.dp)
 val focus=remember{FocusRequester()}
 val keyboard=LocalSoftwareKeyboardController.current
 val ink=if(dark)Color(0xFFF8F4F0)else Color(0xFF26353C)
 val placeholder=if(ar)"ابحث عن أغنية أو فنان"else "Search songs or artists"
 Box(Modifier.fillMaxWidth().padding(top=6.dp,bottom=10.dp).height(53.dp)
  .shadow(4.dp,shape).clip(shape).border(1.35.dp,Color.White.copy(alpha=.9f),shape)){
  Canvas(Modifier.fillMaxSize()){
   val w=size.width;val h=size.height
   val base=if(dark)listOf(Color(0xFF285365),Color(0xFF453843))else listOf(Color(0xFFB9F0F7),Color(0xFFE6F7F5),Color(0xFFFFF4E9))
   drawRect(Brush.horizontalGradient(if(ar)base else base.reversed()))
   fun x(f:Float)=if(ar)w*f else w*(1f-f)
   val rose=Path().apply{
    moveTo(x(.88f),0f);lineTo(x(1f),0f);lineTo(x(1f),h);lineTo(x(.72f),h)
    cubicTo(x(.80f),h*.94f,x(.79f),h*.54f,x(.83f),h*.28f)
    cubicTo(x(.85f),h*.12f,x(.86f),h*.03f,x(.88f),0f);close()
   }
   drawPath(rose,Brush.verticalGradient(listOf(Color(0xFFF16B96),Color(0xFFE63D77),Color(0xFFB90E48))))
   val seam=Path().apply{
    moveTo(x(.88f),0f);cubicTo(x(.86f),h*.03f,x(.85f),h*.12f,x(.83f),h*.28f)
    cubicTo(x(.79f),h*.54f,x(.80f),h*.94f,x(.72f),h)
   }
   drawPath(seam,Color.White.copy(alpha=.96f),style=androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
  }
  Row(Modifier.fillMaxSize().padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically){
   Box(Modifier.width(49.dp).fillMaxHeight().clip(CircleShape).clickable{
    if(value.isBlank()){focus.requestFocus();keyboard?.show()}else keyboard?.hide()
   },contentAlignment=Alignment.Center){
    Icon(Icons.Default.Search,if(ar)"بحث"else "Search",tint=Color.White,modifier=Modifier.size(27.dp))
   }
   BasicTextField(value=value,onValueChange=onValueChange,singleLine=true,
    modifier=Modifier.weight(1f).focusRequester(focus).padding(horizontal=4.dp),
    textStyle=TextStyle(color=ink,fontSize=14.sp,textAlign=if(ar)TextAlign.Right else TextAlign.Left),
    cursorBrush=SolidColor(Raspberry),keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
    keyboardActions=KeyboardActions(onSearch={keyboard?.hide()}),
    decorationBox={inner->
     Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.CenterStart){
      if(value.isEmpty())Text(placeholder,color=ink.copy(alpha=.65f),fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.fillMaxWidth(),textAlign=if(ar)TextAlign.Right else TextAlign.Left)
      inner()
     }
    })
   Box(Modifier.padding(horizontal=4.dp).size(32.dp).shadow(2.dp,CircleShape).clip(CircleShape)
    .background(Brush.verticalGradient(listOf(Color(0xFFE7FCFF),Color(0xFF8AD7E8))))
    .border(.9.dp,Color(0xFFDAFAFF),CircleShape).clickable{onValueChange("");focus.requestFocus();keyboard?.show()},
    contentAlignment=Alignment.Center){
    Icon(Icons.Default.Close,if(ar)"مسح البحث"else "Clear search",tint=Color(0xFF126481),modifier=Modifier.size(19.dp))
   }
  }
 }
}

@Composable private fun SmartPlaylistCard(title:String,subtitle:String,count:Int,icon:androidx.compose.ui.graphics.vector.ImageVector,variant:Int,dark:Boolean,ar:Boolean,onClick:()->Unit){
 val shape=RoundedCornerShape(22.dp)
 val tint=when(variant){0->Color(0xFF159AC5);1->Color(0xFFC42C61);else->Color(0xFF368B98)}
 val ink=if(dark)Color(0xFFFFF5F0)else Color(0xFF263440)
 val colors=if(dark)listOf(Color(0xFF3A303B),Color(0xFF28202A))else when(variant){
  0->listOf(Color(0xFFE0F7FF),Color(0xFFFFFBF3))
  1->listOf(Color(0xFFFFE3EC),Color(0xFFFFFAF2))
  else->listOf(Color(0xFFD8F1F0),Color(0xFFFFF8EC))
 }
 Row(Modifier.fillMaxWidth().heightIn(min=98.dp).shadow(5.dp,shape).clip(shape)
  .background(Brush.horizontalGradient(colors)).border(1.dp,Color.White.copy(alpha=if(dark).2f else .95f),shape)
  .clickable(onClick=onClick).padding(13.dp),verticalAlignment=Alignment.CenterVertically){
  val iconShape=RoundedCornerShape(16.dp)
  Box(Modifier.size(58.dp).shadow(4.dp,iconShape).clip(iconShape)
   .background(Brush.verticalGradient(listOf(lerp(tint,Color.White,.35f),tint)))
   .border(1.dp,Color.White.copy(alpha=.75f),iconShape),contentAlignment=Alignment.Center){
   Icon(icon,null,tint=Color.White,modifier=Modifier.size(29.dp))
  }
  Column(Modifier.weight(1f).padding(horizontal=12.dp)){
   Text(title,fontSize=17.sp,fontWeight=FontWeight.ExtraBold,color=ink)
   Spacer(Modifier.height(4.dp))
   Text(subtitle,fontSize=12.sp,color=ink.copy(alpha=.7f),maxLines=2,overflow=TextOverflow.Ellipsis)
   Spacer(Modifier.height(4.dp))
   Text("$count "+if(ar)"أغنية" else "tracks",fontSize=11.sp,fontWeight=FontWeight.Bold,color=if(dark)Color(0xFFB9E9F9)else tint)
  }
  Icon(if(ar)Icons.Default.KeyboardArrowLeft else Icons.Default.KeyboardArrowRight,null,tint=tint,modifier=Modifier.size(25.dp))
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
private object LocalCoverCache{
 val images=object:android.util.LruCache<Long,android.graphics.Bitmap>(16*1024*1024){
  override fun sizeOf(key:Long,value:android.graphics.Bitmap)=value.allocationByteCount
 }
 val missing=android.util.LruCache<Long,Boolean>(512)
}
@Composable private fun TrackCover(song:Song,modifier:Modifier,iconSize:Dp){
 val context=LocalContext.current
 val art by produceState<android.graphics.Bitmap?>(LocalCoverCache.images.get(song.id),song.id){
  value=LocalCoverCache.images.get(song.id)
  if(value==null&&LocalCoverCache.missing.get(song.id)!=true){
   value=withContext(Dispatchers.IO){
    runCatching{
     val retriever=android.media.MediaMetadataRetriever()
     try{
      retriever.setDataSource(context,ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,song.id))
      val bytes=retriever.embeddedPicture
      if(bytes==null){LocalCoverCache.missing.put(song.id,true);null}else{
       val bounds=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
       android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
       var sample=1
       while(maxOf(bounds.outWidth,bounds.outHeight)/sample>800)sample*=2
       val opts=android.graphics.BitmapFactory.Options().apply{inSampleSize=sample}
       android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)?.also{LocalCoverCache.images.put(song.id,it)}
      }
     }finally{retriever.release()}
    }.getOrNull()
   }
  }
 }
 Box(modifier.clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(listOf(Color(0xFF83D4F5),Raspberry))),contentAlignment=Alignment.Center){if(art!=null)Image(art!!.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)else Icon(Icons.Default.MusicNote,null,tint=Color.White,modifier=Modifier.size(iconSize))}
}

// Concept 6: lightweight context menu, attached to its actual trigger.
// The position provider flips the menu upward when there is insufficient room below.
@Composable private fun SongOverflow(dark:Boolean,ar:Boolean,menu:@Composable (Boolean,()->Unit)->Unit){
 var expanded by remember{mutableStateOf(false)}
 Box{
  IconButton(onClick={expanded=true},modifier=Modifier.size(42.dp)){
   Icon(Icons.Default.MoreVert,if(ar)"خيارات الأغنية" else "Song options",tint=if(dark)Color(0xFFFFF4F7)else Color(0xFF211B20))
  }
  if(expanded)menu(true,{expanded=false})
 }
}

@Composable private fun AnchoredMusicMenu(expanded:Boolean,dark:Boolean,onDismiss:()->Unit,content:@Composable ColumnScope.()->Unit){
 if(!expanded)return
 val density=LocalDensity.current
 val inset=with(density){8.dp.roundToPx()}
 val pointerInset=with(density){19.dp.roundToPx()}
 var above by remember{mutableStateOf(false)}
 var pointerX by remember{mutableIntStateOf(pointerInset)}
 val positioner=remember(inset,pointerInset){
  object:androidx.compose.ui.window.PopupPositionProvider{
   override fun calculatePosition(anchorBounds:IntRect,windowSize:IntSize,layoutDirection:LayoutDirection,popupContentSize:IntSize):IntOffset{
    val center=(anchorBounds.left+anchorBounds.right)/2
    val width=popupContentSize.width
    val preferred=if(layoutDirection==LayoutDirection.Rtl)center-pointerInset else center-width+pointerInset
    val x=preferred.coerceIn(inset,(windowSize.width-width-inset).coerceAtLeast(inset))
    val fitsBelow=anchorBounds.bottom+popupContentSize.height+inset<=windowSize.height
    above=!fitsBelow&&(anchorBounds.top>=popupContentSize.height+inset||anchorBounds.top>windowSize.height-anchorBounds.bottom)
    val y=(if(above)anchorBounds.top-popupContentSize.height else anchorBounds.bottom)
     .coerceIn(inset,(windowSize.height-popupContentSize.height-inset).coerceAtLeast(inset))
    pointerX=(center-x).coerceIn(pointerInset,(width-pointerInset).coerceAtLeast(pointerInset))
    return IntOffset(x,y)
   }
  }
 }
 val surface=if(dark)Color(0xFF382C34)else Color(0xFFFFF8EB)
 val accent=if(dark)Color(0xFFFF82AA)else Raspberry
 androidx.compose.ui.window.Popup(popupPositionProvider=positioner,onDismissRequest=onDismiss,
  properties=androidx.compose.ui.window.PopupProperties(focusable=true)){
  Column(Modifier.width(196.dp)){
   if(!above)Canvas(Modifier.fillMaxWidth().height(8.dp)){
    val x=pointerX.toFloat()
    drawPath(Path().apply{moveTo(x,0f);lineTo(x-6.dp.toPx(),size.height);lineTo(x+6.dp.toPx(),size.height);close()},accent)
   }
   val shape=RoundedCornerShape(12.dp)
   Column(Modifier.fillMaxWidth().shadow(3.dp,shape).clip(shape).background(surface)
    .border(.7.dp,if(dark)Color(0xFF66515D)else Color(0xFFE6D7C2),shape)){
    Box(Modifier.fillMaxWidth().height(3.dp).background(accent))
    Column(Modifier.fillMaxWidth().heightIn(max=320.dp).verticalScroll(rememberScrollState()).padding(vertical=2.dp),content=content)
   }
   if(above)Canvas(Modifier.fillMaxWidth().height(8.dp)){
    val x=pointerX.toFloat()
    drawPath(Path().apply{moveTo(x,size.height);lineTo(x-6.dp.toPx(),0f);lineTo(x+6.dp.toPx(),0f);close()},surface)
   }
  }
 }
}

@Composable private fun ContextMusicRow(label:String,icon:androidx.compose.ui.graphics.vector.ImageVector,dark:Boolean,selected:Boolean=false,onClick:()->Unit){
 val ink=if(dark)Color(0xFFFFF4ED)else Color(0xFF173A4B)
 val iconColor=if(dark)Color(0xFF7DDBEE)else Color(0xFF087C9E)
 Row(Modifier.fillMaxWidth().heightIn(min=44.dp).background(if(selected)if(dark)Color(0xFF63404E)else Color(0xFFFBE0E9)else Color.Transparent)
  .clickable(onClick=onClick).padding(horizontal=11.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically){
  Icon(icon,null,tint=iconColor,modifier=Modifier.size(19.dp))
  Spacer(Modifier.width(9.dp))
  Text(label,Modifier.weight(1f),fontSize=13.sp,color=ink,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
  if(selected)Icon(Icons.Default.Check,null,tint=if(dark)Color(0xFFFF9CBD)else Raspberry,modifier=Modifier.size(16.dp))
 }
}

@Composable private fun RaspberryHome(
 songs:List<Song>,current:Song?,playing:Boolean,ar:Boolean,dark:Boolean,modifier:Modifier,
 visibleTabs:List<String>,tab:String,favorites:Set<String>,sort:Int,onTab:(String)->Unit,onSort:(Int)->Unit,
 play:(Song,List<Song>)->Unit,menu:@Composable (Song,Boolean,()->Unit)->Unit,search:()->Unit,
 scan:()->Unit,openGroup:(String,String)->Unit
){
 fun t(a:String,b:String)=if(ar)a else b
 val ink=if(dark)Color(0xFFFFF4F7) else Color(0xFF211B20)
 val muted=ink.copy(alpha=.62f)
 val keyColor=if(dark)Color(0xFFFF9CBD) else Raspberry
 val paper=if(dark)Color(0xFF33252D) else Color(0xFFFFFCFA)
 var sortOpen by remember{mutableStateOf(false)}
 val tracks=remember(songs,sort,tab,favorites){
  val source=if(tab=="favorites")songs.filter{it.id.toString() in favorites}else songs
  when(sort){
   1->source.sortedBy{it.artist.lowercase()}
   2->source.sortedBy{it.duration}
   3->source.sortedByDescending{it.duration}
   4->source.sortedWith(compareByDescending<Song>{it.dateAdded}.thenByDescending{it.id})
   5->source.sortedWith(compareBy<Song>{it.dateAdded}.thenBy{it.id})
   else->source.sortedBy{it.title.lowercase()}
  }
 }
 Column(modifier.fillMaxSize().padding(horizontal=16.dp)){
  Row(Modifier.fillMaxWidth().height(62.dp),verticalAlignment=Alignment.CenterVertically){
   Text(t("المكتبة","Library"),Modifier.weight(1f),fontSize=27.sp,fontWeight=FontWeight.ExtraBold,color=ink)
   IconButton(onClick=search){Icon(Icons.Default.Search,t("بحث","Search"),tint=ink)}
   Box{
    Box(Modifier.size(42.dp).shadow(5.dp,RoundedCornerShape(12.dp))
     .clip(RoundedCornerShape(12.dp)).background(Brush.verticalGradient(listOf(Color(0xFFC94A74),Color(0xFF8C1740))))
     .clickable{sortOpen=true}.padding(9.dp),contentAlignment=Alignment.Center){
     Icon(Icons.Default.Sort,t("ترتيب","Sort"),tint=Color.White)
    }
    if(sortOpen){
     val labels=listOf(t("الاسم","Title"),t("الفنان","Artist"),t("الأقصر مدة","Shortest"),t("الأطول مدة","Longest"),
      t("من الأحدث للأقدم","Newest first"),t("من الأقدم للأحدث","Oldest first"))
     val icons=listOf(Icons.Default.SortByAlpha,Icons.Default.Person,Icons.Default.Timer,Icons.Default.Schedule,Icons.Default.ArrowDownward,Icons.Default.ArrowUpward)
     AnchoredMusicMenu(sortOpen,dark,{sortOpen=false}){
      labels.forEachIndexed{i,label->ContextMusicRow(label,icons[i],dark,selected=sort==i){onSort(i);sortOpen=false}}
     }
    }
   }
  }
  // Raised, unified segmented capsule inspired by concept 14.
  Row(Modifier.fillMaxWidth().padding(top=5.dp,bottom=15.dp)
   .shadow(3.dp,RoundedCornerShape(28.dp)).clip(RoundedCornerShape(28.dp))
   .background(Brush.verticalGradient(if(dark)listOf(Color(0xFF59404E),Color(0xFF382630))else listOf(Color(0xFFFFF4F8),Color(0xFFF7D8E3))))
   .border(1.dp,Color.White.copy(alpha=if(dark).09f else .70f),RoundedCornerShape(28.dp)).padding(3.dp),
   verticalAlignment=Alignment.CenterVertically){
   visibleTabs.forEach{key->
    val active=key==tab
    Box(Modifier.weight(1f).height(41.dp).then(if(active)Modifier.shadow(2.dp,RoundedCornerShape(24.dp))else Modifier)
     .clip(RoundedCornerShape(24.dp)).background(if(active)Brush.verticalGradient(listOf(Color(0xFFC54270),Color(0xFF941B48)))else Brush.verticalGradient(listOf(Color.Transparent,Color.Transparent)))
     .clickable{onTab(key)},contentAlignment=Alignment.Center){
     Text(libraryTabLabel(key,ar),fontSize=if(visibleTabs.size>4)10.sp else 12.sp,fontWeight=FontWeight.Bold,color=if(active)Color.White else ink,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
   }
  }
  if(songs.isEmpty()){
   Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
    Icon(Icons.Default.MusicNote,null,tint=keyColor,modifier=Modifier.size(52.dp))
    Text(t("لا توجد ملفات صوتية","No audio files"),color=ink,modifier=Modifier.padding(12.dp))
    Button(onClick=scan){Text(t("فحص الهاتف","Scan device"))}
   }
  }else if(tab=="songs"||tab=="favorites"){
   if(tracks.isEmpty()){
    Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
     Icon(Icons.Default.FavoriteBorder,null,tint=keyColor,modifier=Modifier.size(48.dp))
     Text(t("لا توجد أغاني في المفضلة","No favorite songs"),color=ink,modifier=Modifier.padding(12.dp))
    }
   }else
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
      }else SongOverflow(dark,ar){expanded,dismiss->menu(s,expanded,dismiss)}
     }
     if(!active)HorizontalDivider(Modifier.padding(horizontal=9.dp),color=ink.copy(alpha=.055f))
    }
   }
  }else{
   val groups=remember(songs,tab,sort){
    val entries=songs.groupBy{when(tab){"artist"->it.artist;"album"->it.album;else->it.folder}}.entries.toList()
    when(sort){
     4->entries.sortedByDescending{it.value.maxOf{song->song.dateAdded}}
     5->entries.sortedBy{it.value.minOf{song->song.dateAdded}}
     2->entries.sortedBy{it.value.sumOf{song->song.duration}}
     3->entries.sortedByDescending{it.value.sumOf{song->song.duration}}
     else->entries.sortedBy{it.key.lowercase()}
    }
   }
   LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(horizontal=1.dp,vertical=3.dp),
    verticalArrangement=Arrangement.spacedBy(5.dp)){
    itemsIndexed(groups,key={_,entry->entry.key}){index,entry->
     val shape=RoundedCornerShape(19.dp)
     val cyan=index%2==0
     val card=if(dark)Color(0xFF362D34)else Color(0xFFFCF7F0)
     val accent=if(dark){if(cyan)Color(0xFF244E58)else Color(0xFF623849)}
      else{if(cyan)Color(0xFFD5F4F8)else Color(0xFFFFDCE8)}
     val iconColor=if(dark)Color(0xFF7DDCEB)else Color(0xFF18B5CE)
     Box(Modifier.fillMaxWidth().height(54.dp).clip(shape).background(card)
      .border(.7.dp,ink.copy(alpha=if(dark).13f else .075f),shape)
      .clickable{openGroup(entry.key,tab)}){
      Canvas(Modifier.align(Alignment.CenterStart).width(94.dp).fillMaxHeight()){
       val w=size.width;val h=size.height
       fun x(v:Float)=if(ar)w-v else v
       val curve=Path().apply{
        moveTo(x(0f),0f);lineTo(x(w*.38f),0f)
        cubicTo(x(w*.67f),0f,x(w*.52f),h*.60f,x(w*.79f),h*.90f)
        quadraticBezierTo(x(w*.89f),h,x(w),h)
        lineTo(x(0f),h);close()
       }
       drawPath(curve,accent)
      }
      Row(Modifier.fillMaxSize().padding(horizontal=9.dp),verticalAlignment=Alignment.CenterVertically){
       Box(Modifier.width(52.dp).fillMaxHeight(),contentAlignment=Alignment.Center){
        if(tab=="album")SongArt(entry.value.first(),40.dp)
        else Icon(if(tab=="artist")Icons.Default.Person else Icons.Default.Folder,null,
         tint=iconColor,modifier=Modifier.size(27.dp))
       }
       Column(Modifier.weight(1f).padding(start=8.dp,end=10.dp)){
        Text(entry.key,fontSize=14.sp,fontWeight=FontWeight.Bold,color=ink,maxLines=1,overflow=TextOverflow.Ellipsis)
        Text("${entry.value.size} "+t("أغنية","songs"),fontSize=11.sp,
         color=if(tab=="folder")keyColor else muted,fontWeight=if(tab=="folder")FontWeight.Bold else FontWeight.Normal,maxLines=1)
       }
       Icon(if(ar)Icons.Default.KeyboardArrowLeft else Icons.Default.KeyboardArrowRight,null,tint=muted,modifier=Modifier.size(19.dp))
      }
     }
    }
   }
  }
 }
}

// Approved concept 4: flat ivory edge-to-edge dock, rounded-square player
// icon, and a continuous cyan lower contour with a gentle central dip.
@Composable private fun Design7Navigation(active:String,ar:Boolean,dark:Boolean,onNavigate:(String)->Unit){
 fun t(a:String,b:String)=if(ar)a else b
 val ink=if(dark)Color(0xFFF8F3F2)else Color(0xFF102A43)
 val selected=if(dark)Color(0xFFFF9BBC)else Color(0xFFEB1761)
 val ivory=if(dark)Color(0xFF382F35)else Color(0xFFFFF8EE)
 val cyan=if(dark)Color(0xFF54C9DB)else Color(0xFF24CAD4)
 val keys=listOf("home","lists","player","favorites","settings")
 val labels=listOf(t("الرئيسية","Home"),t("قوائمي","My lists"),t("المشغل","Player"),t("المفضلة","Favorites"),t("المزيد","More"))
 val icons=listOf(Icons.Outlined.OutlineHome,Icons.Default.QueueMusic,Icons.Default.MusicNote,Icons.Default.FavoriteBorder,Icons.Outlined.OutlineSettings)
 Box(Modifier.fillMaxWidth().height(68.dp)){
  Canvas(Modifier.matchParentSize()){
   val w=size.width;val h=size.height
   val edge=1.dp.toPx();val base=h-7.dp.toPx();val corner=25.dp.toPx().coerceAtMost(w*.12f)
   val center=w/2f;val dipWidth=32.dp.toPx();val dip=5.dp.toPx()
   val contour=Path().apply{
    moveTo(edge,base-corner*.72f)
    cubicTo(edge,base-corner*.18f,corner*.43f,base,corner,base)
    lineTo(center-dipWidth,base)
    cubicTo(center-dipWidth*.55f,base,center-dipWidth*.55f,base+dip,center,base+dip)
    cubicTo(center+dipWidth*.55f,base+dip,center+dipWidth*.55f,base,center+dipWidth,base)
    lineTo(w-corner,base)
    cubicTo(w-corner*.43f,base,w-edge,base-corner*.18f,w-edge,base-corner*.72f)
   }
   val body=Path().apply{
    addPath(contour);lineTo(w-edge,0f);lineTo(edge,0f);close()
   }
   drawPath(body,ivory)
   drawLine(if(dark)Color(0xFF5A4952)else Color(0xFFE9DDD0),Offset(0f,.5.dp.toPx()),Offset(w,.5.dp.toPx()),strokeWidth=.6.dp.toPx())
   drawPath(contour,cyan,style=androidx.compose.ui.graphics.drawscope.Stroke(width=2.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
  }
  Row(Modifier.fillMaxSize().padding(start=6.dp,end=6.dp,bottom=8.dp),verticalAlignment=Alignment.Top){
   keys.forEachIndexed{i,key->
    val isActive=active==key
    Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(12.dp)).clickable{onNavigate(key)},
     horizontalAlignment=Alignment.CenterHorizontally){
     Box(Modifier.height(35.dp).fillMaxWidth(),contentAlignment=Alignment.Center){
      if(key=="player"){
       Box(Modifier.width(36.dp).height(30.dp).clip(RoundedCornerShape(9.dp)).background(Color(0xFFED1762)),contentAlignment=Alignment.Center){
        Icon(icons[i],labels[i],tint=Color.White,modifier=Modifier.size(23.dp))
       }
      }else Icon(icons[i],labels[i],tint=ink,modifier=Modifier.size(23.dp))
     }
     Text(labels[i],fontSize=if(ar)11.sp else 10.sp,fontWeight=FontWeight.Medium,color=ink,maxLines=1,overflow=TextOverflow.Ellipsis)
     Spacer(Modifier.height(3.dp))
     if(isActive)Box(Modifier.size(5.5.dp).clip(CircleShape).background(selected))
    }
   }
  }
 }
}

// Final compact design: old blue/rose S-seam, only three transport controls.
// The 54dp transparent overlay draws only its capsule and audio ribbons.
@Composable private fun CompactMusicTransport(playing:Boolean,ar:Boolean,previous:()->Unit,toggle:()->Unit,next:()->Unit,swipeGesture:Modifier=Modifier,dismissProgress:()->Float={0f},dismissTravel:Float=0f){
 fun t(a:String,b:String)=if(ar)a else b
 BoxWithConstraints(Modifier.fillMaxWidth().height(54.dp),contentAlignment=Alignment.Center){
  val width=(maxWidth*.42f).coerceIn(138.dp,178.dp)
  val capsule=RoundedCornerShape(24.dp)
  Box(Modifier.width(width+4.dp).height(54.dp).then(swipeGesture),contentAlignment=Alignment.Center){
   Box(Modifier.fillMaxSize().graphicsLayer{
    val progress=dismissProgress().coerceIn(0f,1f)
    translationY=dismissTravel*progress
    scaleX=1f-.66f*progress
    scaleY=scaleX
    alpha=1f-progress
   },contentAlignment=Alignment.Center){
   if(playing)CompactTransportWaves(Modifier.width(width+4.dp).height(54.dp))
   Box(Modifier.width(width).height(42.dp).shadow(5.dp,capsule).clip(capsule)){
   Canvas(Modifier.fillMaxSize()){
    val w=size.width;val h=size.height
    drawRect(Brush.verticalGradient(listOf(Color(0xFFFFF0F5),Color(0xFFFFD5E3),Color(0xFFF8ABC9))))
    val blue=Path().apply{
     moveTo(0f,0f);lineTo(w*.68f,0f)
     cubicTo(w*.58f,h*.02f,w*.54f,h*.47f,w*.47f,h*.70f)
     cubicTo(w*.42f,h*.94f,w*.37f,h,w*.29f,h)
     lineTo(0f,h);close()
    }
    drawPath(blue,Brush.verticalGradient(listOf(Color(0xFFE0F9FF),Color(0xFFACE8F8),Color(0xFF57BDD9))))
    val seam=Path().apply{
     moveTo(w*.68f,0f)
     cubicTo(w*.58f,h*.02f,w*.54f,h*.47f,w*.47f,h*.70f)
     cubicTo(w*.42f,h*.94f,w*.37f,h,w*.29f,h)
    }
    drawPath(seam,Color.White.copy(alpha=.92f),style=androidx.compose.ui.graphics.drawscope.Stroke(1.3.dp.toPx()))
   }
   CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){
    Row(Modifier.fillMaxSize().border(1.4.dp,Color.White.copy(alpha=.94f),capsule).padding(horizontal=4.dp),
     verticalAlignment=Alignment.CenterVertically){
     Box(Modifier.weight(1f).fillMaxHeight().clickable(onClick=previous),contentAlignment=Alignment.Center){
      Icon(Icons.Default.SkipPrevious,t("الأغنية السابقة","Previous track"),tint=Color(0xFF075477),modifier=Modifier.size(25.dp))
     }
     Box(Modifier.size(36.dp).shadow(3.dp,CircleShape).clip(CircleShape)
      .background(Brush.verticalGradient(listOf(Color(0xFFAFF2FF),Color(0xFF26C8EC),Color(0xFF009DC1))))
      .border(1.2.dp,Color(0xFFF1FDFF),CircleShape).clickable(onClick=toggle),contentAlignment=Alignment.Center){
      Icon(if(playing)Icons.Default.Pause else Icons.Default.PlayArrow,
       t("تشغيل أو إيقاف","Play or pause"),tint=Color.White,modifier=Modifier.size(23.dp))
     }
     Box(Modifier.weight(1f).fillMaxHeight().clickable(onClick=next),contentAlignment=Alignment.Center){
      Icon(Icons.Default.SkipNext,t("الأغنية التالية","Next track"),tint=Color(0xFF075477),modifier=Modifier.size(25.dp))
     }
    }
   }
  }
  }
  }
 }
}

// Two slim stereo ribbons hug the capsule rather than taking over the page.
// The display responds to the same real spectrum as the full player.
@Composable private fun CompactTransportWaves(modifier:Modifier){
 val frame by AudioFrames.frames.collectAsState()
 val phase by rememberInfiniteTransition(label="mini-wave").animateFloat(0f,(2*PI).toFloat(),
  infiniteRepeatable(tween(1600,easing=LinearEasing),RepeatMode.Restart),label="mini-phase")
 Canvas(modifier){
  val bands=frame.bands
  val half=(bands.size/2).coerceAtLeast(1)
  var low=0f;var high=0f
  for(i in bands.indices){
   if(i<half)low+=bands[i].coerceIn(0f,1f)else high+=bands[i].coerceIn(0f,1f)
  }
  low/=half
  high/=(bands.size-half).coerceAtLeast(1)
  val gradient=Brush.horizontalGradient(colorStops=arrayOf(
   0f to Color(0xFF15C6E9).copy(alpha=.25f),.12f to Color(0xFF00C6ED),
   .50f to Color(0xFFFFCBDC),.88f to Color(0xFFF04A94),1f to Color(0xFFF04A94).copy(alpha=.25f)))
  val edge=21.dp.toPx()
  for(side in listOf(-1f,1f)){
   val path=Path()
   for(i in 0..48){
    val t=i/48f
    val envelope=sin(PI.toFloat()*t).coerceAtLeast(0f)
    val lobes=sin(2f*PI.toFloat()*t).let{it*it}
    val energy=if(t<.5f)low else high
    val pulse=.65f+.35f*sin(phase+t*6f+side*.8f)
    val rise=(.5f+lobes*(1.1f+2.8f*energy)*pulse)*envelope
    val y=center.y+side*(edge+rise.dp.toPx())
    if(i==0)path.moveTo(t*size.width,y)else path.lineTo(t*size.width,y)
   }
   drawPath(path,gradient,style=androidx.compose.ui.graphics.drawscope.Stroke(1.35.dp.toPx(),cap=StrokeCap.Round))
  }
 }
}

@Composable private fun SettingsHero(ar:Boolean,dark:Boolean){
 Box(Modifier.fillMaxWidth()){
  Canvas(Modifier.matchParentSize()){
   val w=size.width;val h=size.height
   val path=Path().apply{
    moveTo(0f,0f);lineTo(w,0f);lineTo(w,h*.76f)
    cubicTo(w*.83f,h*.58f,w*.66f,h*.97f,w*.49f,h*.94f)
    cubicTo(w*.29f,h*.93f,w*.18f,h*.60f,0f,h);close()
   }
   val top=if(dark)Color(0xFF711A3D)else Color(0xFFB53C66)
   drawPath(path,Brush.verticalGradient(listOf(top,Color(0xFF9E2451))))
   drawPath(path,Color(0xFFFFD5E3).copy(alpha=.8f),style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
  }
  Row(Modifier.fillMaxWidth().statusBarsPadding().height(77.dp).padding(bottom=12.dp),
   horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
   Icon(Icons.Default.Settings,null,tint=Color.White,modifier=Modifier.size(28.dp))
   Spacer(Modifier.width(9.dp))
   Text(if(ar)"المزيد" else "More",fontSize=25.sp,fontWeight=FontWeight.ExtraBold,color=Color.White)
  }
 }
}

@Composable private fun SettingsPage(
 modifier:Modifier,miniClearance:Dp,ar:Boolean,dark:Boolean,style:Int,wave:Int,visual:Boolean,sleep:Long,playing:Boolean,
 tabOrder:List<String>,hiddenTabs:Set<String>,onTabs:(List<String>,Set<String>)->Unit,
 onDark:(Boolean)->Unit,onLanguage:(Boolean)->Unit,onStyle:(Int)->Unit,onWave:(Int)->Unit,
 onVisual:(Boolean)->Unit,scan:()->Unit,timer:()->Unit,onInfo:(String)->Unit
){
 fun t(a:String,b:String)=if(ar)a else b
 val ink=if(dark)Color(0xFFFFF4F8)else Color(0xFF271C24)
 val muted=ink.copy(alpha=.68f)
 val context=LocalContext.current
 val version=remember(context){installedMusicVersion(context)}
 val styleNames=listOf(t("كاسيت 3D","Cassette 3D"),t("دائري","Circle"),t("كلاسيكي","Retro"),t("أسطوانة","Vinyl"))
 val waveNames=listOf(t("مستطيلات","Bars"),t("موجة ناعمة","Wave"),t("دائرية","Ring"),t("انعكاس","Mirror"))
 var picker by remember{mutableStateOf("")}
 Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp,vertical=8.dp),
  verticalArrangement=Arrangement.spacedBy(13.dp)){
  SettingsGroup(t("مظهر المشغل","Player appearance"),Icons.Default.PlayCircleOutline,false,dark){
   SettingsChoice(Icons.Default.PlayCircleOutline,t("تصميم المشغل","Player design"),styleNames.getOrElse(style){styleNames.first()},dark){picker="style"}
   SettingsDivider(dark)
   SettingsChoice(Icons.Default.GraphicEq,t("شكل الموجات","Waveform"),waveNames.getOrElse(wave){waveNames.first()},dark){picker="wave"}
   Box(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=5.dp).height(40.dp)
    .clip(RoundedCornerShape(16.dp)).background(if(dark)Color(0xFF3B2B37)else Color(0xFFFFF6EE)),
    contentAlignment=Alignment.Center){
    val previewFrame by AudioFrames.frames.collectAsState()
    Canvas(Modifier.fillMaxWidth(.78f).height(28.dp)){
     val bands=if(visual&&playing)previewFrame.bands else FloatArray(0)
     val bars=27;val step=size.width/bars;val width=step*.54f
     for(i in 0 until bars){
      val example=((sin(i*.36f).absoluteValue*.58f)+.15f)*(.5f+.5f*sin(i*.91f).absoluteValue)
      val level=if(bands.isEmpty())example else bands[(i*bands.size/bars).coerceAtMost(bands.lastIndex)]
      val barH=(size.height*level).coerceAtLeast(2.dp.toPx())
      val tint=lerp(Color(0xFF28BEEB),Color(0xFFE95597),i.toFloat()/(bars-1))
      drawRoundRect(tint,Offset(i*step+(step-width)/2,(size.height-barH)/2),Size(width,barH),CornerRadius(2.dp.toPx()))
     }
    }
   }
  }
  SettingsGroup(t("التشغيل","Playback"),Icons.Default.Headphones,true,dark){
   SettingsToggle(Icons.Default.GraphicEq,t("الموجات الحية","Live visualizer"),visual,dark,onVisual)
   SettingsDivider(dark)
   SettingsChoice(Icons.Default.Timer,t("مؤقت النوم","Sleep timer"),
    if(sleep>System.currentTimeMillis())t("مفعّل","On")else t("إيقاف","Off"),dark,timer)
  }
  SettingsGroup(t("المكتبة والتطبيق","Library & app"),Icons.Default.Layers,false,dark){
   SettingsChoice(Icons.Default.ViewWeek,t("ترتيب تبويبات المكتبة","Library tabs"),"${tabOrder.count{it !in hiddenTabs}}",dark){picker="tabs"}
   SettingsDivider(dark)
   SettingsChoice(Icons.Default.Refresh,t("إعادة فحص الملفات","Rescan files"),"",dark,scan)
   SettingsDivider(dark)
   SettingsChoice(Icons.Default.Language,t("اللغة","Language"),if(ar)"العربية" else "English",dark){picker="language"}
   SettingsDivider(dark)
   SettingsToggle(Icons.Default.DarkMode,t("الوضع الداكن","Dark mode"),dark,dark,onDark)
  }
  SettingsGroup(t("عن التطبيق","About & legal"),Icons.Default.Info,true,dark){
   SettingsChoice(Icons.Default.PrivacyTip,t("سياسة الخصوصية","Privacy policy"),"",dark){onInfo("privacy")}
   SettingsDivider(dark)
   SettingsChoice(Icons.Default.Gavel,t("إخلاء المسؤولية","Disclaimer"),"",dark){onInfo("disclaimer")}
   SettingsDivider(dark)
   SettingsChoice(Icons.Default.Info,t("لمحة عن التطبيق","About the app"),version.name,dark){onInfo("about")}
   SettingsDivider(dark)
   SettingsChoice(Icons.Default.Person,t("معلومات عن مطور التطبيق","About the developer"),"",dark){onInfo("developer")}
  }
  SettingsGroup(t("دعم التطبيق","Support the app"),Icons.Default.FavoriteBorder,false,dark){
   SettingsChoice(Icons.Default.Share,t("مشاركة التطبيق","Share the app"),"",dark){shareMusicApp(context)}
   SettingsDivider(dark)
   SettingsChoice(Icons.Default.StarRate,t("تقييم التطبيق","Rate the app"),"",dark){openMusicPlayStore(context,context.packageName)}
  }
  Spacer(Modifier.height(3.dp+miniClearance))
 }
 if(picker=="tabs"){
  MusicSettingsDialog(t("تخصيص تبويبات المكتبة","Customize library tabs"),Icons.Default.ViewWeek,ar,dark,{picker=""}){
   Text(t("رتّب التبويبات التي تظهر في المكتبة كما تحب.","Arrange and show your preferred library tabs."),fontSize=13.sp,color=muted,modifier=Modifier.padding(bottom=8.dp))
   Column(Modifier.heightIn(max=320.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
    tabOrder.forEachIndexed{i,key->
     val shown=key !in hiddenTabs
     Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if(dark)Color(0xFF473840)else Color(0xFFE6F5F7)).padding(horizontal=7.dp,vertical=2.dp),verticalAlignment=Alignment.CenterVertically){
      Text(libraryTabLabel(key,ar),Modifier.weight(1f),fontWeight=FontWeight.SemiBold,fontSize=13.sp,color=ink)
      IconButton(onClick={val order=tabOrder.toMutableList();val moved=order.removeAt(i);order.add(i-1,moved);onTabs(order,hiddenTabs)},enabled=i>0,modifier=Modifier.size(32.dp)){Icon(Icons.Default.KeyboardArrowUp,t("تحريك لأعلى","Move up"),tint=ink)}
      IconButton(onClick={val order=tabOrder.toMutableList();val moved=order.removeAt(i);order.add(i+1,moved);onTabs(order,hiddenTabs)},enabled=i<tabOrder.lastIndex,modifier=Modifier.size(32.dp)){Icon(Icons.Default.KeyboardArrowDown,t("تحريك لأسفل","Move down"),tint=ink)}
      Switch(checked=shown,onCheckedChange={checked->onTabs(tabOrder,if(checked)hiddenTabs-key else hiddenTabs+key)},enabled=!shown||tabOrder.count{it !in hiddenTabs}>1,modifier=Modifier.graphicsLayer{scaleX=.78f;scaleY=.78f},colors=SwitchDefaults.colors(checkedTrackColor=Raspberry,checkedThumbColor=Color.White))
     }
    }
   }
   Spacer(Modifier.height(15.dp))
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)){
    MusicDialogButton(t("استعادة الافتراضي","Reset"),Modifier.weight(1f),false,dark){onTabs(allLibraryTabs,setOf("favorites"))}
    MusicDialogButton(t("تم","Done"),Modifier.weight(1f),true,dark){picker=""}
   }
  }
 }else if(picker.isNotEmpty()){
  val items=when(picker){"style"->styleNames;"wave"->waveNames;else->listOf("العربية","English")}
  val selected=when(picker){"style"->style;"wave"->wave;else->if(ar)0 else 1}
  var draft by remember(picker){mutableIntStateOf(selected.coerceIn(0,items.lastIndex))}
  val optionIcons=when(picker){
   "style"->listOf(Icons.Default.LibraryMusic,Icons.Default.RadioButtonChecked,Icons.Default.MusicNote,Icons.Default.Album)
   "wave"->listOf(Icons.Default.GraphicEq,Icons.Default.GraphicEq,Icons.Default.RadioButtonChecked,Icons.Default.Equalizer)
   else->listOf(Icons.Default.Language,Icons.Default.Language)
  }
  val heading=when(picker){"style"->t("تصميم المشغل","Player design");"wave"->t("شكل الموجات","Waveform");else->t("اللغة","Language")}
  MusicSettingsDialog(heading,when(picker){"style"->Icons.Default.PlayCircleOutline;"wave"->Icons.Default.GraphicEq;else->Icons.Default.Language},ar,dark,{picker=""}){
   Text(when(picker){"style"->t("اختر التصميم الذي يناسبك","Choose your player design");"wave"->t("اختر شكل الموجات المفضل لديك","Choose your favorite waveform");else->t("اختر لغة التطبيق","Choose app language")},color=muted,fontSize=13.sp,modifier=Modifier.padding(bottom=12.dp))
   items.indices.chunked(2).forEach{row->
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)){
     row.forEach{i->MusicOptionCapsule(items[i],optionIcons[i],draft==i,Modifier.weight(1f),dark,if(picker=="wave")i else -1){draft=i}}
    }
    Spacer(Modifier.height(9.dp))
   }
   Spacer(Modifier.height(5.dp))
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)){
    MusicDialogButton(t("إلغاء","Cancel"),Modifier.weight(1f),false,dark){picker=""}
    MusicDialogButton(t("تم","Done"),Modifier.weight(1f),true,dark){
     when(picker){"style"->onStyle(draft);"wave"->onWave(draft);else->onLanguage(draft==0)}
     picker=""
    }
   }
  }
 }
}

// Wide ivory dialog with the signature raspberry ribbon, inspired by Mihrab.
@Composable private fun MusicSettingsDialog(title:String,icon:androidx.compose.ui.graphics.vector.ImageVector,ar:Boolean,dark:Boolean,onDismiss:()->Unit,compact:Boolean=false,content:@Composable ColumnScope.()->Unit){
 androidx.compose.ui.window.Dialog(onDismissRequest=onDismiss,properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)){
  val shape=RoundedCornerShape(23.dp)
  val body=if(dark)Color(0xFF342831)else Color(0xFFFFF4E3)
  Column(Modifier.widthIn(max=if(compact)340.dp else 420.dp).fillMaxWidth(if(compact).84f else .91f).shadow(9.dp,shape).clip(shape).background(body).border(1.dp,Color.White.copy(alpha=if(dark).2f else .95f),shape)){
   Box(Modifier.fillMaxWidth().height(55.dp)){
    Canvas(Modifier.fillMaxSize()){
     val w=size.width;val h=size.height
     val ribbon=Path().apply{
      if(ar){
       moveTo(w*.24f,0f);lineTo(w,0f);lineTo(w,h)
       cubicTo(w*.95f,h*.75f,w*.88f,h*.72f,w*.77f,h*.73f);lineTo(w*.39f,h*.73f)
       cubicTo(w*.30f,h*.73f,w*.31f,h*.10f,w*.24f,0f)
      }else{
       moveTo(0f,0f);lineTo(w*.76f,0f);cubicTo(w*.69f,h*.10f,w*.70f,h*.73f,w*.61f,h*.73f)
       lineTo(w*.23f,h*.73f);cubicTo(w*.12f,h*.72f,w*.05f,h*.75f,0f,h)
      }
      close()
     }
     drawPath(ribbon,Brush.horizontalGradient(if(ar)listOf(Color(0xFFF36B95),Color(0xFFBF2058))else listOf(Color(0xFFBF2058),Color(0xFFF36B95))))
    }
    Row(Modifier.align(Alignment.TopStart).fillMaxWidth(.76f).height(43.dp).padding(horizontal=15.dp),verticalAlignment=Alignment.CenterVertically){
     Icon(icon,null,tint=Color.White,modifier=Modifier.size(22.dp));Spacer(Modifier.width(8.dp))
     Text(title,color=Color.White,fontSize=18.sp,fontWeight=FontWeight.ExtraBold,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
   }
   Column(Modifier.fillMaxWidth().padding(start=16.dp,end=16.dp,top=6.dp,bottom=17.dp),content=content)
  }
 }
}

@Composable private fun MusicDialogButton(label:String,modifier:Modifier,primary:Boolean,dark:Boolean,onClick:()->Unit){
 val shape=RoundedCornerShape(26.dp)
 val colors=if(primary)listOf(Color(0xFFE84C7C),Color(0xFFBA194E))else if(dark)listOf(Color(0xFF436C7D),Color(0xFF2A5369))else listOf(Color(0xFFE2F8FF),Color(0xFFC4EAFB))
 val ink=if(primary||dark)Color.White else Color(0xFF07577F)
 Box(modifier.heightIn(min=46.dp).shadow(2.dp,shape).clip(shape).background(Brush.verticalGradient(colors)).border(1.dp,if(primary)Color(0xFFF597B5)else Color(0xFF2585A8),shape).clickable(onClick=onClick).padding(horizontal=5.dp,vertical=7.dp),contentAlignment=Alignment.Center){
  Text(label,color=ink,fontSize=13.sp,fontWeight=FontWeight.ExtraBold,textAlign=androidx.compose.ui.text.style.TextAlign.Center,maxLines=2)
 }
}

// Compact vertical actions for the library and song menus. Settings retain
// their separate two-column selection grid.
@Composable private fun MusicActionRow(label:String,icon:androidx.compose.ui.graphics.vector.ImageVector,selected:Boolean,dark:Boolean,onClick:()->Unit){
 val shape=RoundedCornerShape(20.dp)
 val ink=if(selected||dark)Color.White else Color(0xFF174B65)
 val colors=if(selected)listOf(Color(0xFFE75E8B),Color(0xFFBD1C50))else if(dark)listOf(Color(0xFF405764),Color(0xFF30434E))else listOf(Color(0xFFEAFBFF),Color(0xFFD5EEF7))
 Row(Modifier.fillMaxWidth().heightIn(min=43.dp).shadow(if(selected)2.dp else 1.dp,shape).clip(shape)
  .background(Brush.verticalGradient(colors)).border(1.dp,if(selected)Color(0xFFF6A3BE)else Color(0xFF99CBDC),shape)
  .clickable(onClick=onClick).padding(horizontal=13.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
  Icon(icon,null,tint=ink,modifier=Modifier.size(19.dp))
  Spacer(Modifier.width(9.dp))
  Text(label,Modifier.weight(1f),fontSize=13.sp,fontWeight=FontWeight.SemiBold,color=ink,maxLines=2,overflow=TextOverflow.Ellipsis)
  if(selected)Icon(Icons.Default.Check,null,tint=Color.White,modifier=Modifier.size(16.dp))
 }
}

@Composable private fun MusicOptionCapsule(label:String,icon:androidx.compose.ui.graphics.vector.ImageVector,selected:Boolean,modifier:Modifier,dark:Boolean,wavePreview:Int,onClick:()->Unit){
 val shape=RoundedCornerShape(24.dp)
 val colors=if(selected)listOf(Color(0xFFE65D8A),Color(0xFFBA194D))else if(dark)listOf(Color(0xFF485B6A),Color(0xFF34434F))else listOf(Color(0xFFE5F8FF),Color(0xFFD0EBF5))
 val ink=if(selected||dark)Color.White else Color(0xFF175575)
 Row(modifier.height(63.dp).shadow(if(selected)3.dp else 1.dp,shape).clip(shape).background(Brush.verticalGradient(colors)).border(1.dp,if(selected)Color(0xFFFFB2C9)else Color(0xFF91CCE3),shape).clickable(onClick=onClick).padding(horizontal=9.dp),verticalAlignment=Alignment.CenterVertically){
  if(wavePreview>=0)MusicWaveOptionPreview(wavePreview,ink,Modifier.size(25.dp))else Icon(icon,null,tint=ink,modifier=Modifier.size(23.dp))
  Spacer(Modifier.width(6.dp));Text(label,Modifier.weight(1f),fontSize=12.sp,fontWeight=FontWeight.ExtraBold,color=ink,maxLines=2,overflow=TextOverflow.Ellipsis)
  if(selected)Icon(Icons.Default.Check,null,tint=Color.White,modifier=Modifier.size(15.dp))
 }
}

@Composable private fun MusicWaveOptionPreview(mode:Int,color:Color,modifier:Modifier){
 Canvas(modifier){
  val w=size.width;val h=size.height
  if(mode==2){
   drawCircle(color,radius=minOf(w,h)*.32f,style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
   for(i in 0..11){val a=i*2*PI/12;val v=Offset(cos(a).toFloat(),sin(a).toFloat());drawLine(color,center+v*(w*.36f),center+v*(w*.46f),strokeWidth=1.2.dp.toPx())}
  }else if(mode==1){
   val p=Path()
   for(i in 0..28){val x=i*w/28;val y=h*.5f+sin(i*.43f)*h*.28f;if(i==0)p.moveTo(x,y)else p.lineTo(x,y)}
   drawPath(p,color,style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(),cap=StrokeCap.Round))
  }else{
   for(i in 0..6){val x=(i+.5f)*w/7;val height=h*(.2f+.65f*abs(sin((i+1)*.74f)))
    if(mode==3)drawLine(color,Offset(x,h*.5f-height/2),Offset(x,h*.5f+height/2),strokeWidth=w*.085f,cap=StrokeCap.Round)
    else drawRoundRect(color,Offset(x-w*.045f,h-height),Size(w*.09f,height),CornerRadius(1.dp.toPx()))
   }
  }
 }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun MusicSleepTimerDialog(ar:Boolean,dark:Boolean,sleep:Long,onDismiss:()->Unit,onSet:(Int)->Unit,onCancelTimer:()->Unit){
 fun t(a:String,b:String)=if(ar)a else b
 var now by remember(sleep){mutableLongStateOf(System.currentTimeMillis())}
 LaunchedEffect(sleep){while(sleep>now){delay(1000);now=System.currentTimeMillis()}}
 val active=sleep>now
 val initial=if(active)((sleep-System.currentTimeMillis()+59999L)/60000L).toInt().coerceIn(1,120)else 30
 var minutes by remember(sleep){mutableIntStateOf(initial)}
 val ink=if(dark)Color(0xFFFFF4ED)else Color(0xFF17364B)
 val label=if(minutes<60)t("$minutes دقيقة","$minutes min")else if(minutes%60==0)t(if(minutes==60)"ساعة"else "ساعتان","${minutes/60} h")else t("ساعة و${minutes%60} دقيقة","1 h ${minutes%60} min")
 MusicSettingsDialog(t("مؤقت النوم","Sleep timer"),Icons.Default.Bedtime,ar,dark,onDismiss){
  Text(t("أوقف تشغيل الموسيقى تلقائيًا بعد المدة المحددة.","Automatically stop playback after the chosen time."),color=ink,fontSize=13.sp,modifier=Modifier.padding(bottom=12.dp))
  Box(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(18.dp)).background(Brush.verticalGradient(if(dark)listOf(Color(0xFF3F5A69),Color(0xFF283B4A))else listOf(Color(0xFFE3F8FF),Color(0xFFCFEDFA)))),contentAlignment=Alignment.Center){
   Column(horizontalAlignment=Alignment.CenterHorizontally){
    Text(label,color=if(dark)Color(0xFFB4EEFF)else Raspberry,fontSize=24.sp,fontWeight=FontWeight.ExtraBold)
    if(active){
     val remaining=((sleep-now).coerceAtLeast(0L)/1000L).toInt()
     val clock=String.format(java.util.Locale.ROOT,"%02d:%02d:%02d",remaining/3600,(remaining/60)%60,remaining%60)
     Text(t("المتبقي: $clock","Remaining: $clock"),fontSize=11.sp,color=ink.copy(alpha=.7f))
    }
   }
  }
  CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){
   Slider(value=minutes.toFloat(),onValueChange={minutes=it.roundToInt().coerceIn(1,120)},valueRange=1f..120f,colors=SliderDefaults.colors(thumbColor=Raspberry,activeTrackColor=Color(0xFF3BBDE5),inactiveTrackColor=Color(0xFFB9D8E3)),modifier=Modifier.fillMaxWidth().padding(top=9.dp))
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
    Text(t("دقيقة","1 min"),fontSize=12.sp,color=ink)
    Text(t("ساعتان","2 hours"),fontSize=12.sp,color=ink)
   }
  }
  Spacer(Modifier.height(14.dp))
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)){
   MusicDialogButton(if(active)t("إلغاء المؤقت","Cancel timer")else t("إلغاء","Cancel"),Modifier.weight(1f),false,dark){if(active)onCancelTimer()else onDismiss()}
   MusicDialogButton(if(active)t("تحديث المؤقت","Update timer")else t("تشغيل المؤقت","Set timer"),Modifier.weight(1f),true,dark){onSet(minutes)}
  }
 }
}

@Composable private fun SettingsGroup(
 title:String,icon:androidx.compose.ui.graphics.vector.ImageVector,blue:Boolean,dark:Boolean,content:@Composable ColumnScope.()->Unit
){
 val shape=RoundedCornerShape(21.dp)
 val titleColor=if(dark)Color.White else if(blue)Color(0xFF174A75)else Raspberry
 val header=if(blue){
  if(dark)listOf(Color(0xFF4A7996),Color(0xFF315C7A))else listOf(Color(0xFFE4F8FF),Color(0xFFB6DAEF))
 }else{
  if(dark)listOf(Color(0xFF92516B),Color(0xFF623247))else listOf(Color(0xFFFFE9ED),Color(0xFFF8CAD6))
 }
 Column(Modifier.fillMaxWidth().shadow(4.dp,shape).clip(shape)
  .background(Brush.verticalGradient(header)).border(1.dp,Color.White.copy(alpha=if(dark).2f else .9f),shape)){
  Row(Modifier.fillMaxWidth().height(34.dp).padding(horizontal=13.dp),verticalAlignment=Alignment.CenterVertically){
   Icon(icon,null,tint=titleColor,modifier=Modifier.size(22.dp))
   Spacer(Modifier.width(8.dp))
   Text(title,fontWeight=FontWeight.ExtraBold,fontSize=16.sp,color=titleColor,maxLines=1)
  }
  Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
   .background(if(dark)Color(0xFF342831)else Color(0xFFFFF9F2))
   .border(1.dp,Color.White.copy(alpha=if(dark).10f else .85f),RoundedCornerShape(18.dp))
   .padding(horizontal=5.dp,vertical=1.dp),content=content)
 }
}

@Composable private fun SettingsChoice(icon:androidx.compose.ui.graphics.vector.ImageVector,title:String,value:String,dark:Boolean,action:()->Unit){
 val ink=if(dark)Color(0xFFFFF4F8)else Color(0xFF271C24)
 Row(Modifier.fillMaxWidth().heightIn(min=46.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick=action)
  .padding(horizontal=9.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
  Icon(icon,null,tint=if(dark)Color(0xFFFF9DBD)else Raspberry,modifier=Modifier.size(23.dp))
  Spacer(Modifier.width(9.dp))
  Text(title,Modifier.weight(1f),color=ink,fontSize=13.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
  if(value.isNotEmpty())Text(value,color=ink.copy(alpha=.78f),fontSize=12.sp,fontWeight=FontWeight.Medium,maxLines=1)
  Spacer(Modifier.width(5.dp))
  Icon(if(LocalLayoutDirection.current==LayoutDirection.Rtl)Icons.Default.KeyboardArrowLeft else Icons.Default.KeyboardArrowRight,null,tint=ink.copy(alpha=.8f),modifier=Modifier.size(18.dp))
 }
}

@Composable private fun SettingsToggle(icon:androidx.compose.ui.graphics.vector.ImageVector,title:String,checked:Boolean,dark:Boolean,action:(Boolean)->Unit){
 val ink=if(dark)Color(0xFFFFF4F8)else Color(0xFF271C24)
 Row(Modifier.fillMaxWidth().height(46.dp).padding(horizontal=9.dp),verticalAlignment=Alignment.CenterVertically){
  Icon(icon,null,tint=if(dark)Color(0xFFFF9DBD)else Raspberry,modifier=Modifier.size(23.dp))
  Spacer(Modifier.width(9.dp))
  Text(title,Modifier.weight(1f),color=ink,fontSize=13.sp,fontWeight=FontWeight.SemiBold,maxLines=1)
  Switch(checked=checked,onCheckedChange=action,modifier=Modifier.graphicsLayer{scaleX=.80f;scaleY=.80f},
   colors=SwitchDefaults.colors(checkedTrackColor=Color(0xFFC83B6C),checkedThumbColor=Color.White,
    uncheckedTrackColor=if(dark)Color(0xFF68505D)else Color(0xFFE3D4D6),uncheckedThumbColor=Color.White,
    uncheckedBorderColor=Color.Transparent))
 }
}

@Composable private fun SettingsDivider(dark:Boolean){
 HorizontalDivider(Modifier.padding(horizontal=9.dp),color=if(dark)Color.White.copy(alpha=.08f)else Color(0xFFEADFD9))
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

// Reference 26: a rendered metal cassette shell, dynamic album artwork beneath
// its transparent label window, and native interactive playback controls.
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun CassettePlayer(
 song:Song?,playing:Boolean,pos:Long,duration:Long,visual:Boolean,wave:Int,dark:Boolean,ar:Boolean,
 favorite:Boolean,shuffle:Boolean,repeat:Int,modifier:Modifier,back:()->Unit,settings:()->Unit,
 queue:()->Unit,fav:()->Unit,toggle:()->Unit,prev:()->Unit,next:()->Unit,shuffleAction:()->Unit,
 repeatAction:()->Unit,seek:(Float)->Unit,timer:()->Unit,waves:()->Unit,search:()->Unit,motionPaused:Boolean
){
 fun t(a:String,b:String)=if(ar)a else b
 val ink=if(dark)Color(0xFFFFF4EF)else Color(0xFF10283C)
 val berry=if(dark)Color(0xFFFF9BBE)else Raspberry
 val ivory=if(dark)Color(0xFF39313B)else Color(0xFFFFF3E3)
 val cream=if(dark)Color(0xFF302832)else Color(0xFFF7E9D8)
 val blues=if(dark)listOf(Color(0xFF21475D),Color(0xFF315F78),Color(0xFF193549))else listOf(Color(0xFFAEE8F8),Color(0xFF8BD7EC),Color(0xFF79C8DF))
 BoxWithConstraints(modifier.fillMaxSize().background(Brush.verticalGradient(blues))){
  val bodyHeight=maxHeight
  val cassetteWidth=minOf(maxWidth*.86f,390.dp)
  val cassetteHeight=cassetteWidth*(1054f/1492f)
  val eqHeight=(maxHeight*.105f).coerceIn(60.dp,83.dp)
  val gap=((bodyHeight-65.dp-cassetteHeight-eqHeight-49.dp-78.dp)*.22f).coerceIn(9.dp,29.dp)
  // Design 6: a softly flowing ivory surface, floating cassette and a
  // clean flat transport row. Keep the actual cassette texture and reels.
  Canvas(Modifier.matchParentSize()){
   val w=size.width;val h=size.height
   val blueUnderlay=Path().apply{
    moveTo(0f,h*.28f);cubicTo(w*.19f,h*.13f,w*.39f,h*.20f,w*.62f,h*.13f)
    cubicTo(w*.78f,h*.08f,w*.90f,h*.045f,w,h*.08f)
    lineTo(w,h*.84f);cubicTo(w*.68f,h*.99f,w*.28f,h*1.01f,0f,h*.88f);close()
   }
   drawPath(blueUnderlay,if(dark)Color(0xFF315669)else Color(0xFFC6EDF5))
   val sheet=Path().apply{
    moveTo(0f,h*.29f)
    cubicTo(w*.23f,h*.16f,w*.41f,h*.215f,w*.63f,h*.15f)
    cubicTo(w*.79f,h*.105f,w*.91f,h*.07f,w,h*.105f)
    lineTo(w,h*.80f)
    cubicTo(w*.76f,h*.91f,w*.48f,h*.99f,w*.23f,h*.92f)
    cubicTo(w*.11f,h*.89f,w*.04f,h*.85f,0f,h*.82f);close()
   }
   drawPath(sheet,Brush.verticalGradient(listOf(ivory,cream,ivory)))
  }
  Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min=bodyHeight).padding(horizontal=15.dp),
   horizontalAlignment=Alignment.CenterHorizontally){
   CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){
    Row(Modifier.fillMaxWidth().height(60.dp),verticalAlignment=Alignment.CenterVertically){
     Row(Modifier.width(80.dp),verticalAlignment=Alignment.CenterVertically){
      PlayerFavoriteButton(song!=null,favorite,ar,ink,berry,fav)
      IconButton(onClick=search,modifier=Modifier.size(36.dp)){Icon(Icons.Default.Search,t("بحث","Search"),tint=ink,modifier=Modifier.size(21.dp))}
     }
     Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally){
      Text(t("المشغل","Now playing"),fontSize=22.sp,fontWeight=FontWeight.ExtraBold,color=ink)
      Text("Real Music Player",fontSize=12.sp,fontWeight=FontWeight.Medium,color=ink,maxLines=1)
     }
     Box(Modifier.width(80.dp),contentAlignment=Alignment.CenterEnd){
      IconButton(onClick=back){Icon(Icons.Default.KeyboardArrowDown,t("رجوع","Back"),tint=ink)}
     }
    }
   }
   Spacer(Modifier.height(gap))
   CassetteArtwork(song,ar,playing&&!motionPaused,Modifier.width(cassetteWidth).height(cassetteHeight))
   Spacer(Modifier.height(gap))
   val eqShape=RoundedCornerShape(18.dp)
   Box(Modifier.fillMaxWidth().height(eqHeight).shadow(3.dp,eqShape).clip(eqShape)
    .background(if(dark)Color(0xFF43363C)else Color(0xFFFFF7EB))
    .border(1.dp,Color.White.copy(alpha=if(dark).18f else .85f),eqShape)
    .padding(horizontal=12.dp,vertical=8.dp),contentAlignment=Alignment.Center){
    if(wave==0)CassetteSpectrum(visual,playing,Modifier.fillMaxSize(),motionPaused)
    else LiveMusicWave(visual&&playing,wave,berry,motionPaused)
   }
   Spacer(Modifier.height(gap*.45f))
   CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){
    Row(Modifier.fillMaxWidth().height(43.dp).padding(horizontal=2.dp),verticalAlignment=Alignment.CenterVertically){
     Text(time(pos),fontSize=12.sp,fontWeight=FontWeight.Bold,color=ink)
     Slider(value=if(duration>0)(pos.toFloat()/duration).coerceIn(0f,1f)else 0f,onValueChange=seek,enabled=duration>0,
      modifier=Modifier.weight(1f).padding(horizontal=8.dp),
      thumb={Box(Modifier.size(15.dp).shadow(1.dp,CircleShape).clip(CircleShape).background(berry).border(2.dp,Color.White,CircleShape))},
      track={state->Canvas(Modifier.fillMaxWidth().height(4.dp)){
       drawRoundRect(if(dark)Color(0xFF7D6875)else Color(0xFFC8BCAD),cornerRadius=CornerRadius(size.height/2))
       drawRoundRect(berry,size=Size(size.width*state.value.coerceIn(0f,1f),size.height),cornerRadius=CornerRadius(size.height/2))
      }})
     Text(time(duration),fontSize=12.sp,fontWeight=FontWeight.Bold,color=ink)
    }
    Spacer(Modifier.height(gap*.35f))
    Row(Modifier.fillMaxWidth().height(78.dp),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
     Box(Modifier.size(43.dp).clip(CircleShape).background(if(shuffle)berry.copy(alpha=.16f)else Color.Transparent).clickable(onClick=shuffleAction),contentAlignment=Alignment.Center){
      Icon(Icons.Default.Shuffle,if(shuffle)t("تشغيل عشوائي مفعّل","Shuffle enabled")else t("تشغيل عشوائي متوقف","Shuffle off"),tint=berry,modifier=Modifier.size(23.dp))
     }
     IconButton(onClick=prev){Icon(Icons.Default.SkipPrevious,t("السابق","Previous"),tint=ink,modifier=Modifier.size(27.dp))}
     Box(Modifier.size(65.dp).shadow(4.dp,CircleShape).clip(CircleShape)
      .background(Brush.verticalGradient(listOf(Color(0xFFE64A7B),Color(0xFFC31D51))))
      .border(1.dp,Color(0xFFFFA4C0),CircleShape).clickable(onClick=toggle),contentAlignment=Alignment.Center){
      Icon(if(playing)Icons.Default.Pause else Icons.Default.PlayArrow,t("تشغيل أو إيقاف","Play or pause"),tint=Color.White,modifier=Modifier.size(34.dp))
     }
     IconButton(onClick=next){Icon(Icons.Default.SkipNext,t("التالي","Next"),tint=ink,modifier=Modifier.size(27.dp))}
     Box(Modifier.size(43.dp).clip(CircleShape).background(if(repeat!=Player.REPEAT_MODE_OFF)berry.copy(alpha=.16f)else Color.Transparent).clickable(onClick=repeatAction),contentAlignment=Alignment.Center){
      val label=when(repeat){Player.REPEAT_MODE_ONE->t("تكرار الأغنية الحالية","Repeat current song");Player.REPEAT_MODE_ALL->t("تكرار القائمة","Repeat playlist");else->t("التكرار متوقف","Repeat off")}
      Icon(if(repeat==Player.REPEAT_MODE_ONE)Icons.Default.RepeatOne else Icons.Default.Repeat,label,tint=berry,modifier=Modifier.size(23.dp))
     }
    }
   }
   Spacer(Modifier.height(gap))
  }
 }
}

private val Design13RailShape=object:Shape{
 override fun createOutline(size:Size,layoutDirection:LayoutDirection,density:Density):Outline{
  val w=size.width;val h=size.height
  val path=Path().apply{
   moveTo(w*.12f,h*.18f)
   cubicTo(w*.02f,h*.18f,0f,h*.31f,0f,h*.50f)
   cubicTo(0f,h*.69f,w*.02f,h*.82f,w*.12f,h*.82f)
   lineTo(w*.31f,h*.82f)
   cubicTo(w*.40f,h*.82f,w*.42f,h*.99f,w*.50f,h*.99f)
   cubicTo(w*.58f,h*.99f,w*.60f,h*.82f,w*.69f,h*.82f)
   lineTo(w*.88f,h*.82f)
   cubicTo(w*.98f,h*.82f,w,h*.69f,w,h*.50f)
   cubicTo(w,h*.31f,w*.98f,h*.18f,w*.88f,h*.18f)
   lineTo(w*.69f,h*.18f)
   cubicTo(w*.60f,h*.18f,w*.58f,h*.01f,w*.50f,h*.01f)
   cubicTo(w*.42f,h*.01f,w*.40f,h*.18f,w*.31f,h*.18f)
   close()
  }
  return Outline.Generic(path)
 }
}

@Composable private fun Design13Utility(icon:androidx.compose.ui.graphics.vector.ImageVector,label:String,modifier:Modifier,ink:Color,tint:Color,action:()->Unit){
 Column(modifier.fillMaxHeight().clickable(onClick=action).padding(horizontal=3.dp),
  horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
  Icon(icon,label,tint=tint,modifier=Modifier.size(26.dp))
  Spacer(Modifier.height(5.dp))
  Text(label,color=ink,fontSize=11.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
 }
}

@Composable private fun CassetteArtwork(song:Song?,ar:Boolean,playing:Boolean,modifier:Modifier){
 val bitmap=ImageBitmap.imageResource(R.drawable.cassette_shell)
 val angle=remember{mutableFloatStateOf(0f)}
 LaunchedEffect(playing){
  if(playing){
   var last=withFrameNanos{it}
   while(true){
    val now=withFrameNanos{it}
    angle.floatValue=(angle.floatValue+(now-last)/1_000_000_000f*105f)%360f
    last=now
   }
  }
 }
 // Artwork placement is physical, not mirrored when the app uses Arabic.
 CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){
 BoxWithConstraints(modifier.shadow(8.dp,RoundedCornerShape(25.dp))){
  val w=maxWidth;val h=maxHeight
  // Album and text are rendered behind the transparent opening of the actual
  // raster asset. The illustrated metal and reels are never drawn with code.
  Box(Modifier.absoluteOffset(x=w*.052f,y=h*.125f).width(w*.895f).height(h*.59f)
   .clip(RoundedCornerShape(22.dp)).background(Brush.verticalGradient(listOf(Color(0xFF9AD9F2),Color(0xFFFDF1DB),Color(0xFFFFEBD1))))){
   // The left/top edges follow the metallic window; the S-shaped right
   // and bottom edge sweeps down behind the left reel like the approved mockup.
   val waveShape=GenericShape{size,_->addPath(cassetteAlbumWave(size.width,size.height))}
   Box(Modifier.fillMaxWidth(.54f).fillMaxHeight(.87f).clip(waveShape)
    .background(Brush.linearGradient(listOf(Color(0xFF73B7DA),Raspberry)))){
    if(song!=null)TrackCover(song,Modifier.fillMaxSize(),56.dp)
    else Icon(Icons.Default.MusicNote,null,tint=Color.White.copy(alpha=.8f),modifier=Modifier.align(Alignment.Center).size(51.dp))
   }
   Canvas(Modifier.fillMaxWidth(.54f).fillMaxHeight(.87f)){
    val seam=Path().apply{
     moveTo(size.width*.90f,0f)
     cubicTo(size.width*1.02f,size.height*.16f,size.width*1.04f,size.height*.36f,size.width*.72f,size.height*.52f)
     cubicTo(size.width*.49f,size.height*.63f,size.width*.33f,size.height*.65f,size.width*.25f,size.height*.80f)
     cubicTo(size.width*.15f,size.height*.94f,size.width*.06f,size.height*.99f,0f,size.height)
    }
    drawPath(seam,Color(0xFF5C666B).copy(alpha=.46f),style=androidx.compose.ui.graphics.drawscope.Stroke(2.4.dp.toPx()))
    drawPath(seam,Color(0xFFF5F6F5),style=androidx.compose.ui.graphics.drawscope.Stroke(1.2.dp.toPx()))
   }
  }
  Column(Modifier.absoluteOffset(x=w*.535f,y=h*.151f).width(w*.365f).height(h*.255f).padding(horizontal=3.dp),
   horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
   Text(song?.title?:(if(ar)"اختر أغنية" else "Choose a song"),fontSize=if(w<350.dp)16.sp else 19.sp,fontWeight=FontWeight.ExtraBold,color=Color(0xFF172129),
    maxLines=2,overflow=TextOverflow.Ellipsis,textAlign=androidx.compose.ui.text.style.TextAlign.Center,lineHeight=if(w<350.dp)18.sp else 21.sp)
   val artist=song?.artist?.takeUnless{it.equals("<unknown>",true)||it.equals("Unknown",true)}.orEmpty()
   Spacer(Modifier.height(3.dp))
   Box(Modifier.fillMaxWidth(.78f).height(1.5.dp).background(Brush.horizontalGradient(listOf(Color(0xFFC66A90),Raspberry)),RoundedCornerShape(2.dp)))
   if(artist.isNotBlank()){
    Spacer(Modifier.height(3.dp))
    Text(artist,fontSize=12.sp,fontWeight=FontWeight.Medium,color=Color(0xFF26333B),maxLines=1,overflow=TextOverflow.Ellipsis,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
   }
  }
  Image(bitmap,contentDescription=null,modifier=Modifier.fillMaxSize(),contentScale=ContentScale.FillBounds)
  Canvas(Modifier.fillMaxSize()){
   // The dark tape packs share their respective reel's rotation. Preserve the
   // photographed window and animate the tape texture only inside its openings.
   val tapePhase=angle.floatValue*PI.toFloat()/180f
   val leftTape=Path().apply{
    moveTo(size.width*.357f,size.height*.471f);lineTo(size.width*.440f,size.height*.471f)
    cubicTo(size.width*.454f,size.height*.514f,size.width*.455f,size.height*.580f,size.width*.443f,size.height*.624f)
    lineTo(size.width*.357f,size.height*.624f)
    cubicTo(size.width*.378f,size.height*.574f,size.width*.378f,size.height*.518f,size.width*.357f,size.height*.471f);close()
   }
   val rightTape=Path().apply{
    moveTo(size.width*.557f,size.height*.471f);lineTo(size.width*.642f,size.height*.471f)
    cubicTo(size.width*.621f,size.height*.518f,size.width*.621f,size.height*.574f,size.width*.642f,size.height*.624f)
    lineTo(size.width*.557f,size.height*.624f)
    cubicTo(size.width*.541f,size.height*.580f,size.width*.541f,size.height*.514f,size.width*.557f,size.height*.471f);close()
   }
   listOf(leftTape to .2885f,rightTape to .7105f).forEach{(mask,cx)->
    val pivot=Offset(size.width*cx,size.height*.546f)
    clipPath(mask){
     // Radial tonal variations travel over the actual dark winding texture as
     // the tape passes the stationary window. Both stop at the last phase.
     for(i in 0 until 14){
      val a=tapePhase+i*(2*PI/14).toFloat()
      val direction=Offset(cos(a),sin(a))
      val start=pivot+direction*(size.width*.068f)
      val end=pivot+direction*(size.width*.177f)
      drawLine(Color(0xFF130E0C).copy(alpha=.34f),start,end,strokeWidth=size.width*.007f,cap=StrokeCap.Round)
      val highlight=Offset(-sin(a),cos(a))*(size.width*.004f)
      drawLine(Color(0xFFA58A6D).copy(alpha=.28f),start+highlight,end+highlight,strokeWidth=size.width*.003f,cap=StrokeCap.Round)
     }
    }
   }
   // Rotate actual pixels cropped from the two rendered reel hubs, preserving
   // the metal casing, outer reel surrounds, tape window and optical depth.
   val sourceRadius=(bitmap.width*.074f).roundToInt()
   val radius=size.width*.074f
   listOf(.2885f,.7105f).forEach{cx->
    val pivot=Offset(size.width*cx,size.height*.546f)
    val sourceX=(bitmap.width*cx).roundToInt()
    val sourceY=(bitmap.height*.546f).roundToInt()
    val circle=Path().apply{addOval(androidx.compose.ui.geometry.Rect(pivot.x-radius,pivot.y-radius,pivot.x+radius,pivot.y+radius))}
    clipPath(circle){
     rotate(angle.floatValue,pivot){
      drawImage(bitmap,
       srcOffset=IntOffset(sourceX-sourceRadius,sourceY-sourceRadius),
       srcSize=IntSize(sourceRadius*2,sourceRadius*2),
       dstOffset=IntOffset((pivot.x-radius).roundToInt(),(pivot.y-radius).roundToInt()),
       dstSize=IntSize((radius*2).roundToInt(),(radius*2).roundToInt()))
     }
    }
   }
  }
 }
 }
}

private fun cassetteAlbumWave(w:Float,h:Float)=Path().apply{
 moveTo(0f,0f);lineTo(w*.90f,0f)
 cubicTo(w*1.02f,h*.16f,w*1.04f,h*.36f,w*.72f,h*.52f)
 cubicTo(w*.49f,h*.63f,w*.33f,h*.65f,w*.25f,h*.80f)
 cubicTo(w*.15f,h*.94f,w*.06f,h*.99f,0f,h)
 close()
}

// While the player is moving, keep its last visual frame. Playback and
// the audio-reactive dock continue independently.
@Composable private fun rememberPlayerFrame(frozen:Boolean):State<AudioFrame>{
 return produceState(AudioFrames.frames.value,frozen){
  if(!frozen)AudioFrames.frames.collect{value=it}
 }
}
@Composable private fun LiveMusicWave(enabled:Boolean,wave:Int,color:Color,frozen:Boolean=false){
 val frame by rememberPlayerFrame(frozen)
 WaveView(if(enabled)frame.waveform else ByteArray(0),wave,color)
}
@Composable private fun CassetteSpectrum(visual:Boolean,playing:Boolean,modifier:Modifier,frozen:Boolean=false){
 val frame by rememberPlayerFrame(frozen)
 Canvas(modifier){
  val count=26;val rows=9;val step=size.width/count;val width=step*.79f
  val gap=1.35.dp.toPx();val block=((size.height-gap*(rows-1))/rows).coerceAtLeast(1f)
  for(i in 0 until count){
   val band=i*frame.bands.size/count
   val level=if(playing&&visual&&frame.waveform.isNotEmpty())frame.bands.getOrElse(band){0f}else 0f
   val height=(level*rows).roundToInt().coerceIn(1,rows)
   for(j in 0 until height){
    val x=i*step+(step-width)/2;val y=size.height-(j+1)*block-j*gap
    val color=lerp(Color(0xFF34BCE9),Color(0xFFE66B9A),j.toFloat()/(rows-1))
    drawRoundRect(color,Offset(x,y),Size(width,block),CornerRadius(.8.dp.toPx()))
    drawRect(Color.White.copy(alpha=.32f),Offset(x,y),Size(width,minOf(.7.dp.toPx(),block)))
   }
  }
 }
}

@Composable private fun CassetteUtility(icon:androidx.compose.ui.graphics.vector.ImageVector,label:String,modifier:Modifier,dark:Boolean,action:()->Unit){
 val shape=RoundedCornerShape(25.dp)
 val ink=if(dark)Color(0xFFFFF3F7)else Color(0xFF10243A)
 Column(modifier.height(57.dp).shadow(3.dp,shape).clip(shape)
  .background(Brush.verticalGradient(if(dark)listOf(Color(0xFF51404E),Color(0xFF392C38))else listOf(Color(0xFFFFFCF6),Color(0xFFF9EDE1))))
  .border(1.dp,Color.White.copy(alpha=if(dark).23f else .96f),shape).clickable(onClick=action),
  horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
  Icon(icon,label,tint=if(dark)Color(0xFFFFA3C4)else Raspberry,modifier=Modifier.size(22.dp))
  Text(label,fontWeight=FontWeight.Bold,fontSize=11.sp,color=ink,maxLines=1,overflow=TextOverflow.Ellipsis)
 }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun SkyPlayer(
 song:Song?,playing:Boolean,pos:Long,duration:Long,samples:ByteArray,wave:Int,dark:Boolean,ar:Boolean,
 favorite:Boolean,shuffle:Boolean,repeat:Int,modifier:Modifier,back:()->Unit,settings:()->Unit,
 queue:()->Unit,fav:()->Unit,toggle:()->Unit,prev:()->Unit,next:()->Unit,shuffleAction:()->Unit,
 repeatAction:()->Unit,seek:(Float)->Unit,timer:()->Unit,waves:()->Unit
){
 fun t(a:String,b:String)=if(ar)a else b
 val ink=if(dark)Color(0xFFFFE5EF)else Color(0xFF941C49)
 val secondary=if(dark)Color(0xFFD7EEF9)else Color(0xFF173E59)
 val bg=if(dark)Color(0xFF241D26)else Color(0xFFFFF4E9)
 val shell=RoundedCornerShape(36.dp)
 val blueShape=RoundedCornerShape(topStart=36.dp,topEnd=36.dp,bottomStart=36.dp,bottomEnd=36.dp)
 BoxWithConstraints(modifier.fillMaxSize().background(bg)){
  val h=maxHeight
  val topGap=(h*.035f).coerceIn(10.dp,27.dp)
  val artHeight=(h*.225f).coerceIn(122.dp,180.dp)
  val spectrumHeight=(h*.145f).coerceIn(75.dp,112.dp)
  val controlHeight=(h*.24f).coerceIn(150.dp,190.dp)
  Canvas(Modifier.fillMaxSize()){
   val w=size.width;val height=size.height
   val backWave=Path().apply{
    moveTo(0f,height*.944f);cubicTo(w*.14f,height*.975f,w*.22f,height*.927f,w*.37f,height*.955f)
    cubicTo(w*.55f,height*.992f,w*.69f,height*.93f,w*.82f,height*.953f)
    cubicTo(w*.91f,height*.934f,w*.96f,height*.925f,w,height*.932f);lineTo(w,height);lineTo(0f,height);close()
   }
   drawPath(backWave,Color(0xFF9DDEF4))
   val frontWave=Path().apply{
    moveTo(0f,height*.973f);cubicTo(w*.18f,height*.94f,w*.29f,height*.986f,w*.49f,height*.982f)
    cubicTo(w*.69f,height*.96f,w*.82f,height*.983f,w,height*.955f);lineTo(w,height);lineTo(0f,height);close()
   }
   drawPath(frontWave,Brush.horizontalGradient(listOf(Color(0xFF75C7E9),Color(0xFF41A6CF))))
  }
  Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=14.dp),
   horizontalAlignment=Alignment.CenterHorizontally){
   Row(Modifier.fillMaxWidth().height(58.dp),verticalAlignment=Alignment.CenterVertically){
    IconButton(onClick=settings){Icon(Icons.Default.MoreVert,t("الإعدادات","Settings"),tint=ink,modifier=Modifier.size(27.dp))}
    Text(t("المشغل","Now playing"),Modifier.weight(1f),color=ink,fontWeight=FontWeight.ExtraBold,fontSize=24.sp,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
    IconButton(onClick=back){Icon(Icons.Default.KeyboardArrowDown,t("رجوع","Back"),tint=ink,modifier=Modifier.size(28.dp))}
   }
   Spacer(Modifier.height(topGap))
   // One continuous sculpted body: the blue music display and pink controls.
   Column(Modifier.fillMaxWidth().shadow(7.dp,shell).clip(shell)
    .background(Brush.verticalGradient(if(dark)listOf(Color(0xFF70405E),Color(0xFF513044))else listOf(Color(0xFFFFDCE7),Color(0xFFFFB0CA),Color(0xFFFF99B8))))
    .border(1.dp,if(dark)Color(0xFF9A5871)else Color(0xFFEFA1B9),shell)){
    Column(Modifier.fillMaxWidth().clip(blueShape)
     .background(Brush.verticalGradient(if(dark)listOf(Color(0xFF49778D),Color(0xFF23516C))else listOf(Color(0xFFB9E6FA),Color(0xFF8ACBEA),Color(0xFF559BC9))))
     .border(1.5.dp,Color(0xFFDFF5FF),blueShape).padding(top=17.dp,start=15.dp,end=15.dp,bottom=9.dp)){
     CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){
      Row(Modifier.fillMaxWidth().height(artHeight),verticalAlignment=Alignment.CenterVertically){
       val picture=RoundedCornerShape(22.dp)
       Box(Modifier.weight(1.08f).fillMaxHeight(.96f).shadow(6.dp,picture).clip(picture)
        .border(1.dp,Color.White.copy(alpha=.75f),picture),contentAlignment=Alignment.Center){
        if(song!=null)TrackCover(song,Modifier.fillMaxSize(),58.dp)
        else Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(SkyDeep,Raspberry))),contentAlignment=Alignment.Center){Icon(Icons.Default.MusicNote,null,tint=Color.White,modifier=Modifier.size(54.dp))}
       }
       Box(Modifier.padding(horizontal=12.dp).width(1.dp).fillMaxHeight(.58f).background(Color(0xFF467B9E).copy(alpha=.45f)))
       CompositionLocalProvider(LocalLayoutDirection provides if(ar)LayoutDirection.Rtl else LayoutDirection.Ltr){
        Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
         Text(song?.title?:t("اختر أغنية","Choose a song"),fontSize=23.sp,fontWeight=FontWeight.ExtraBold,color=secondary,maxLines=2,overflow=TextOverflow.Ellipsis,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
         Text(song?.artist?.takeUnless{it.equals("<unknown>",true)||it.equals("Unknown",true)}?:t("",""),fontSize=15.sp,color=secondary.copy(alpha=.76f),maxLines=1,overflow=TextOverflow.Ellipsis)
         IconButton(onClick=fav,modifier=Modifier.size(42.dp)){Icon(if(favorite)Icons.Default.Favorite else Icons.Default.FavoriteBorder,t("المفضلة","Favorite"),tint=Raspberry)}
        }
       }
      }
     }
     Spacer(Modifier.height(6.dp))
     if(wave==0)SkySpectrum(samples,playing,Modifier.fillMaxWidth().height(spectrumHeight))
     else Box(Modifier.fillMaxWidth().height(spectrumHeight),contentAlignment=Alignment.Center){WaveView(samples,wave,Color(0xFFFFD3E4))}
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){
     Column(Modifier.fillMaxWidth().height(controlHeight).padding(horizontal=14.dp,vertical=12.dp),
      horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.SpaceEvenly){
      Row(Modifier.fillMaxWidth().height(45.dp),verticalAlignment=Alignment.CenterVertically){
       Text(time(pos),fontSize=12.sp,fontWeight=FontWeight.Bold,color=Color(0xFF452139))
       Slider(value=if(duration>0)(pos.toFloat()/duration).coerceIn(0f,1f)else 0f,onValueChange=seek,enabled=duration>0,
        modifier=Modifier.weight(1f).padding(horizontal=8.dp),
        thumb={Box(Modifier.size(19.dp).shadow(3.dp,CircleShape).clip(CircleShape).background(Raspberry).border(2.dp,Color.White,CircleShape))},
        track={state->Canvas(Modifier.fillMaxWidth().height(5.dp)){
         drawRoundRect(Color(0xFFCB839F),cornerRadius=CornerRadius(size.height/2))
         drawRoundRect(Raspberry,size=Size(size.width*state.value.coerceIn(0f,1f),size.height),cornerRadius=CornerRadius(size.height/2))
        }})
       Text(time(duration),fontSize=12.sp,fontWeight=FontWeight.Bold,color=Color(0xFF452139))
      }
      Row(Modifier.fillMaxWidth().height(79.dp),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
       IconButton(onClick=shuffleAction){Icon(Icons.Default.Shuffle,t("عشوائي","Shuffle"),tint=if(shuffle)SkyDeep else Raspberry,modifier=Modifier.size(26.dp))}
       IconButton(onClick=prev){Icon(Icons.Default.SkipPrevious,t("السابق","Previous"),tint=Raspberry,modifier=Modifier.size(30.dp))}
       Box(Modifier.size(72.dp).shadow(8.dp,CircleShape).clip(CircleShape)
        .background(Brush.verticalGradient(listOf(Color(0xFFB4E9FB),Color(0xFF63BBDF),Color(0xFF2D8CB9))))
        .border(2.dp,Color(0xFFF2FDFF),CircleShape).clickable(onClick=toggle),contentAlignment=Alignment.Center){
        Icon(if(playing)Icons.Default.Pause else Icons.Default.PlayArrow,t("تشغيل أو إيقاف","Play or pause"),tint=Color.White,modifier=Modifier.size(37.dp))
       }
       IconButton(onClick=next){Icon(Icons.Default.SkipNext,t("التالي","Next"),tint=Raspberry,modifier=Modifier.size(30.dp))}
       IconButton(onClick=repeatAction){Icon(if(repeat==Player.REPEAT_MODE_ONE)Icons.Default.RepeatOne else Icons.Default.Repeat,t("تكرار","Repeat"),tint=if(repeat!=0)SkyDeep else Raspberry,modifier=Modifier.size(26.dp))}
      }
     }
    }
   }
   Spacer(Modifier.height(40.dp))
  }
 }
}

@Composable private fun SkyTextUtility(icon:androidx.compose.ui.graphics.vector.ImageVector,label:String,modifier:Modifier,onClick:()->Unit){
 val shape=RoundedCornerShape(28.dp)
 Row(modifier.height(49.dp).shadow(4.dp,shape).clip(shape)
  .background(Brush.verticalGradient(listOf(Color(0xFFFFFCF6),Color(0xFFF5DCCB))))
  .border(1.dp,Color.White,shape).clickable(onClick=onClick).padding(horizontal=8.dp),
  horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
  Icon(icon,label,tint=Color(0xFF124D70),modifier=Modifier.size(23.dp))
  Spacer(Modifier.width(6.dp));Text(label,color=Color(0xFF124D70),fontWeight=FontWeight.Bold,fontSize=12.sp,maxLines=1)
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
 val frame by AudioFrames.frames.collectAsState()
 Canvas(modifier){
  val num=20;val rows=8
  val step=size.width/num
  val blockWidth=step*.83f
  val gap=1.8.dp.toPx()
  val baseline=size.height-gap
  val blockHeight=(baseline-gap*rows)/rows
  for(i in 0 until num){
   val level=if(playing&&samples.isNotEmpty())frame.bands.getOrElse(i){0f}else 0f
   val count=(level*rows).roundToInt().coerceIn(1,rows)
   val tint=lerp(Color(0xFFF08BC0),Color(0xFF56DDFF),(i.toFloat()/(num-1)).coerceIn(0f,1f))
   val deep=lerp(Color(0xFFDB4C8C),Color(0xFF279CCD),i.toFloat()/(num-1))
   val x=i*step+(step-blockWidth)/2
   for(j in 0 until count){
    val y=baseline-(j+1)*(blockHeight+gap)
    val radius=CornerRadius(1.6.dp.toPx(),1.6.dp.toPx())
    val brush=Brush.verticalGradient(listOf(tint,deep),y,y+blockHeight)
    drawRoundRect(brush,Offset(x,y),Size(blockWidth,blockHeight),radius)
    drawRoundRect(Color.White.copy(alpha=.42f),Offset(x+.5.dp.toPx(),y+.4.dp.toPx()),Size((blockWidth-1.dp.toPx()).coerceAtLeast(0f),.8.dp.toPx()),radius)
   }
  }
 }
}

@Composable private fun FloatingPlayer(song:Song?,playing:Boolean,pos:Long,duration:Long,visual:Boolean,wave:Int,style:Int,dark:Boolean,ar:Boolean,favorite:Boolean,shuffle:Boolean,repeat:Int,modifier:Modifier,back:()->Unit,settings:()->Unit,queue:()->Unit,fav:()->Unit,toggle:()->Unit,prev:()->Unit,next:()->Unit,shuffleAction:()->Unit,repeatAction:()->Unit,seek:(Float)->Unit,timer:()->Unit,waves:()->Unit,search:()->Unit,motionPaused:Boolean){
 if(style==0){
  CassettePlayer(song,playing,pos,duration,visual,wave,dark,ar,favorite,shuffle,repeat,modifier,back,settings,queue,fav,toggle,prev,next,shuffleAction,repeatAction,seek,timer,waves,search,motionPaused)
  return
 }
 fun t(a:String,b:String)=if(ar)a else b
 val ink=if(dark)Color(0xFFFFE9E0)else Color(0xFF30212B)
 val panel=if(dark)Color(0xFF423038)else Color(0xFFFFF8F4)
 val bg=if(dark)listOf(Color(0xFF38232C),Color(0xFF21191D))else listOf(Color(0xFFFFE4D8),Color(0xFFFFF9F3),Color(0xFFFFE5EB))
 val motion=rememberInfiniteTransition(label="cover")
 val float by motion.animateFloat(-5f,5f,infiniteRepeatable(tween(1800,easing=FastOutSlowInEasing),RepeatMode.Reverse),label="float")
 Column(modifier.fillMaxSize().background(Brush.verticalGradient(bg)).verticalScroll(rememberScrollState()).padding(horizontal=20.dp,vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally){
 CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   PlayerFavoriteButton(song!=null,favorite,ar,ink,if(dark)Color(0xFFFF9CBD)else Raspberry,fav)
   Text(t("المشغل","Now playing"),Modifier.weight(1f),fontWeight=FontWeight.SemiBold,textAlign=androidx.compose.ui.text.style.TextAlign.Center,color=ink)
   IconButton(onClick=back){Icon(Icons.Default.KeyboardArrowDown,t("رجوع","Back"),tint=ink)}
  }
 }
 Box(Modifier.fillMaxWidth().height(282.dp),contentAlignment=Alignment.Center){
 Canvas(Modifier.fillMaxSize()){val path=Path();path.moveTo(0f,size.height*.43f);path.cubicTo(size.width*.25f,size.height*.12f,size.width*.70f,size.height*.82f,size.width,size.height*.38f);path.lineTo(size.width,size.height*.63f);path.cubicTo(size.width*.65f,size.height*.95f,size.width*.25f,size.height*.25f,0f,size.height*.67f);path.close();drawPath(path,Brush.horizontalGradient(listOf(Pink.copy(alpha=.24f),Peach.copy(alpha=.12f),Orange.copy(alpha=.24f))))}
 Box(Modifier.align(Alignment.BottomCenter).padding(bottom=17.dp).width(158.dp).height(17.dp).background(Brush.radialGradient(listOf(Pink.copy(alpha=.28f),Color.Transparent)),CircleShape))
 val shape=if(style==1||style==3)CircleShape else RoundedCornerShape(40.dp)
 Box(Modifier.offset(y=if(playing&&!motionPaused)float.dp else 0.dp).graphicsLayer{rotationZ=if(style==0)-6f else 0f}.size(208.dp).shadow(16.dp,shape).background(Brush.linearGradient(listOf(Color(0xFFFFB18B),Pink,Color(0xFFD95B35))),shape).padding(bottom=10.dp,end=7.dp),contentAlignment=Alignment.Center){
 Box(Modifier.fillMaxSize().padding(9.dp).background(Brush.linearGradient(listOf(Color(0xFFFFE5D1),Peach,Orange)),shape).padding(8.dp).clip(shape),contentAlignment=Alignment.Center){if(song!=null)SongArt(song,174.dp)else Icon(Icons.Default.MusicNote,null,tint=Color.White,modifier=Modifier.size(88.dp))}}
 }
 Column(Modifier.fillMaxWidth().padding(horizontal=8.dp),horizontalAlignment=Alignment.CenterHorizontally){Text(song?.title?:t("اختر أغنية","Choose a song"),fontSize=23.sp,fontWeight=FontWeight.Bold,color=ink,maxLines=2,overflow=TextOverflow.Ellipsis,textAlign=androidx.compose.ui.text.style.TextAlign.Center);Text(song?.artist.orEmpty(),fontSize=14.sp,color=ink.copy(alpha=.65f),maxLines=1)}
 Spacer(Modifier.height(16.dp))
 if(wave==0){val frame by rememberPlayerFrame(motionPaused);Canvas(Modifier.fillMaxWidth().height(70.dp)){val samples=if(visual&&playing)frame.waveform else ByteArray(0);val count=40;val step=size.width/count;for(i in 0 until count){val a=if(samples.isEmpty()) .04f else {val j=(i*samples.size/count).coerceAtMost(samples.lastIndex);(abs((samples[j].toInt() and 255)-128)/128f).coerceIn(.04f,1f)};val h=(a*size.height).coerceAtLeast(3.dp.toPx());drawRect(lerp(Orange,Pink,i.toFloat()/count),Offset(i*step,size.height-h),Size(step*.65f,h))}}}else LiveMusicWave(visual&&playing,wave,Orange,motionPaused)
 CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){Slider(value=if(duration>0)(pos.toFloat()/duration).coerceIn(0f,1f)else 0f,onValueChange=seek,enabled=duration>0,colors=SliderDefaults.colors(thumbColor=Pink,activeTrackColor=Orange,inactiveTrackColor=Peach.copy(alpha=.4f)));Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(time(pos),color=ink,fontSize=12.sp);Text(time(duration),color=ink,fontSize=12.sp)}
 Spacer(Modifier.height(16.dp));Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){PlayerKey(Icons.Default.Shuffle,t("عشوائي","Shuffle"),panel,if(shuffle)Pink else ink,shuffleAction);PlayerKey(Icons.Default.SkipPrevious,t("السابق","Previous"),panel,ink,prev);Box(Modifier.size(72.dp).shadow(9.dp,CircleShape).clip(CircleShape).background(Brush.verticalGradient(listOf(Orange,Pink))).clickable(onClick=toggle),contentAlignment=Alignment.Center){Icon(if(playing)Icons.Default.Pause else Icons.Default.PlayArrow,t("تشغيل أو إيقاف","Play or pause"),tint=Color.White,modifier=Modifier.size(36.dp))};PlayerKey(Icons.Default.SkipNext,t("التالي","Next"),panel,ink,next);PlayerKey(if(repeat==Player.REPEAT_MODE_ONE)Icons.Default.RepeatOne else Icons.Default.Repeat,t("تكرار","Repeat"),panel,if(repeat!=0)Pink else ink,repeatAction)}}
 Spacer(Modifier.height(16.dp))
 }
}
@Composable private fun PlayerFavoriteButton(hasSong:Boolean,selected:Boolean,ar:Boolean,ink:Color,accent:Color,onClick:()->Unit){
 IconButton(onClick=onClick,enabled=hasSong,modifier=Modifier.size(44.dp)){
  Icon(if(selected)Icons.Default.Favorite else Icons.Default.FavoriteBorder,
   if(selected){if(ar)"إزالة من المفضلة" else "Remove from favorites"}else{if(ar)"إضافة للمفضلة" else "Add to favorites"},
   tint=if(!hasSong)ink.copy(alpha=.38f)else if(selected)accent else ink,modifier=Modifier.size(25.dp))
 }
}
@Composable private fun PlayerKey(icon:androidx.compose.ui.graphics.vector.ImageVector,label:String,panel:Color,tint:Color,action:()->Unit){Box(Modifier.size(46.dp).shadow(4.dp,CircleShape).clip(CircleShape).background(panel).clickable(onClick=action),contentAlignment=Alignment.Center){Icon(icon,label,tint=tint,modifier=Modifier.size(23.dp))}}
