package com.realmusic.player

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentSkipListMap
import kotlin.math.*
import org.json.JSONObject

// Playback history belongs to the service so listens are counted even when
// the app UI is closed. Counts are local and survive process restarts.
internal object PlayHistory {
 private val mutable=MutableStateFlow<Map<String,Int>>(emptyMap())
 val counts=mutable.asStateFlow()
 private var loaded=false
 @Synchronized fun initialize(context:Context){
  if(loaded)return
  val prefs=context.getSharedPreferences("music",0)
  val data=runCatching{JSONObject(prefs.getString("play_counts","{}")?:"{}")}.getOrDefault(JSONObject())
  mutable.value=data.keys().asSequence().associateWith{data.optInt(it,0).coerceAtLeast(0)}
  loaded=true
 }
 @Synchronized fun record(context:Context,id:String){
  initialize(context)
  val previous=mutable.value[id]?:0
  val next=mutable.value+(id to if(previous==Int.MAX_VALUE)previous else previous+1)
  mutable.value=next
  val json=JSONObject()
  next.forEach{(key,value)->json.put(key,value)}
  context.getSharedPreferences("music",0).edit().putString("play_counts",json.toString()).apply()
 }
}

// The deadline lives in the playback process, independent of Activity lifetime.
internal object PlaybackSleepTimer {
 private val mutable=MutableStateFlow(0L)
 val deadline=mutable.asStateFlow()
 fun set(minutes:Int){mutable.value=System.currentTimeMillis()+minutes.coerceIn(1,120)*60000L}
 fun cancel(){mutable.value=0L}
}

internal data class AudioFrame(val waveform:ByteArray=ByteArray(0),val bands:FloatArray=FloatArray(20))
internal object AudioFrames {
 private val mutable=MutableStateFlow(AudioFrame())
 val frames=mutable.asStateFlow()
 fun publish(frame:AudioFrame){mutable.value=frame}
 fun clear(){mutable.value=AudioFrame()}
}

// Offline spectrum calculation, isolated from the actual playback engine.
private class SpectrumAnalyser {
 private val n=2048
 private val mono=DoubleArray(n)
 private val real=DoubleArray(n)
 private val imag=DoubleArray(n)
 private val window=DoubleArray(n){.5-.5*cos(2*PI*it/(n-1))}
 private var cursor=0
 private val levels=FloatArray(20)
 fun sample(value:Double,rate:Int):AudioFrame?{
  mono[cursor++]=value.coerceIn(-1.0,1.0)
  if(cursor<n)return null
  val frame=analyse(rate)
  mono.copyInto(mono,0,n/2,n)
  cursor=n/2
  return frame
 }
 private fun analyse(rate:Int):AudioFrame{
  for(i in 0 until n){real[i]=mono[i]*window[i];imag[i]=0.0}
  var j=0
  for(i in 1 until n){
   var bit=n shr 1
   while((j and bit)!=0){j=j xor bit;bit=bit shr 1}
   j=j xor bit
   if(i<j){val r=real[i];real[i]=real[j];real[j]=r}
  }
  var len=2
  while(len<=n){
   val angle=-2*PI/len
   val wr=cos(angle);val wi=sin(angle)
   var start=0
   while(start<n){
    var ur=1.0;var ui=0.0
    for(k in 0 until len/2){
     val a=start+k;val b=a+len/2
     val tr=real[b]*ur-imag[b]*ui;val ti=real[b]*ui+imag[b]*ur
     real[b]=real[a]-tr;imag[b]=imag[a]-ti;real[a]+=tr;imag[a]+=ti
     val next=ur*wr-ui*wi;ui=ur*wi+ui*wr;ur=next
    }
    start+=len
   }
   len=len shl 1
  }
  val maxHz=min(10000.0,rate*.45)
  val minHz=65.0
  for(band in levels.indices){
   val low=minHz*(maxHz/minHz).pow(band.toDouble()/levels.size)
   val high=minHz*(maxHz/minHz).pow((band+1).toDouble()/levels.size)
   val from=(low*n/rate).toInt().coerceIn(1,n/2-1)
   val to=ceil(high*n/rate).toInt().coerceIn(from+1,n/2)
   var peak=0.0
   for(bin in from until to)peak=max(peak,hypot(real[bin],imag[bin])*4.0/n)
   val db=20*log10(max(peak,1e-7))
   val target=((db+72)/66).toFloat().coerceIn(0f,1f)
   levels[band]=if(target>levels[band])levels[band]*.25f+target*.75f else levels[band]*.68f+target*.32f
  }
  val waveform=ByteArray(256){i->(128+mono[i*n/256]*127).roundToInt().coerceIn(0,255).toByte()}
  return AudioFrame(waveform,levels.copyOf())
 }
}

private class TrackAnalysis(val uri:Uri,val startMs:Long) {
 val frames=ConcurrentSkipListMap<Long,AudioFrame>()
 @Volatile var playbackMs=startMs
}

private fun MediaFormat.integerOr(key:String,default:Int)=if(containsKey(key))getInteger(key)else default

// Decode only a small moving window ahead of playback. This decoder has no
// connection to the player's AudioTrack or audio sink, and cannot block playback.
private suspend fun analyseTrack(context:Context,analysis:TrackAnalysis){
 val extractor=MediaExtractor()
 var codec:MediaCodec?=null
 try{
  extractor.setDataSource(context,analysis.uri,null)
  val audioTrack=(0 until extractor.trackCount).firstOrNull{
   extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true
  }?:return
  extractor.selectTrack(audioTrack)
  val format=extractor.getTrackFormat(audioTrack)
  val mime=format.getString(MediaFormat.KEY_MIME)?:return
  var rate=format.integerOr(MediaFormat.KEY_SAMPLE_RATE,44100).coerceAtLeast(1)
  var channels=format.integerOr(MediaFormat.KEY_CHANNEL_COUNT,2).coerceAtLeast(1)
  var encoding=AudioFormat.ENCODING_PCM_16BIT
  extractor.seekTo(analysis.startMs*1000,MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
  // Do not compete with playback for a hardware decoder. If a separate
  // software decoder is unavailable, skip the visualizer for this file.
  val infoForAnalysis=MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull{
   !it.isEncoder&&it.supportedTypes.any{type->type.equals(mime,true)}&&
    (if(Build.VERSION.SDK_INT>=29)it.isSoftwareOnly else it.name.startsWith("OMX.google.",true)||it.name.startsWith("c2.android.",true))
  }?:return
  val decoder=MediaCodec.createByCodecName(infoForAnalysis.name)
  codec=decoder
  decoder.configure(format,null,null,0)
  decoder.start()
  val info=MediaCodec.BufferInfo()
  val analyser=SpectrumAnalyser()
  var inputEnded=false
  var outputEnded=false
  var decodedMs=analysis.startMs
  while(currentCoroutineContext().isActive&&!outputEnded){
   if(decodedMs>analysis.playbackMs+1800){
    delay(25)
    continue
   }
   if(!inputEnded){
    val index=decoder.dequeueInputBuffer(10000)
    if(index>=0){
     val buffer=decoder.getInputBuffer(index)?:throw IllegalStateException("Decoder input unavailable")
     buffer.clear()
     val length=extractor.readSampleData(buffer,0)
     if(length<0){
      decoder.queueInputBuffer(index,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
      inputEnded=true
     }else{
      decoder.queueInputBuffer(index,0,length,extractor.sampleTime.coerceAtLeast(0),0)
      extractor.advance()
     }
    }
   }
   val index=decoder.dequeueOutputBuffer(info,10000)
   when{
    index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED->{
     val output=decoder.outputFormat
     rate=output.integerOr(MediaFormat.KEY_SAMPLE_RATE,rate).coerceAtLeast(1)
     channels=output.integerOr(MediaFormat.KEY_CHANNEL_COUNT,channels).coerceAtLeast(1)
     encoding=output.integerOr(MediaFormat.KEY_PCM_ENCODING,AudioFormat.ENCODING_PCM_16BIT)
    }
    index>=0->{
     try{
      val pcm=decoder.getOutputBuffer(index)
      if(pcm!=null&&info.size>0){
       val read=pcm.duplicate().order(ByteOrder.LITTLE_ENDIAN)
       read.limit(info.offset+info.size);read.position(info.offset)
       val floatPcm=encoding==AudioFormat.ENCODING_PCM_FLOAT
       val bytesPerSample=if(floatPcm)4 else 2
       var sampleIndex=0L
       while(read.remaining()>=channels*bytesPerSample){
        var value=0.0
        repeat(channels){value+=if(floatPcm)read.float.toDouble() else read.short.toDouble()/32768.0}
        val stamp=(info.presentationTimeUs.coerceAtLeast(0)+sampleIndex*1000000/rate)/1000
        val frame=analyser.sample(value/channels,rate)
        if(frame!=null&&stamp>=analysis.startMs-250)analysis.frames[stamp]=frame
        decodedMs=stamp
        sampleIndex++
       }
      }
      outputEnded=(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0
     }finally{decoder.releaseOutputBuffer(index,false)}
    }
   }
   // Bound memory even on unusually long files or large decoder outputs.
   analysis.frames.headMap(analysis.playbackMs-1000,false).clear()
   while(analysis.frames.size>180)analysis.frames.pollFirstEntry()
  }
 }catch(cancelled:CancellationException){throw cancelled}
 catch(error:Exception){Log.w("RealMusicPlayer","Spectrum analysis unavailable; playback continues",error)}
 finally{
  codec?.let{runCatching{it.stop()};runCatching{it.release()}}
  runCatching{extractor.release()}
 }
}

@androidx.media3.common.util.UnstableApi
class PlaybackService:MediaSessionService(){
 private var session:MediaSession?=null
 private var engine:ExoPlayer?=null
 private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
 private var analysis:TrackAnalysis?=null
 private var analysisJob:Job?=null
 private var countedMediaId:String?=null
 private fun countPlayingTrack(){
  val player=engine?:return
  val id=player.currentMediaItem?.mediaId?.takeIf{it.isNotBlank()}?:return
  if(player.isPlaying&&countedMediaId!=id){
   countedMediaId=id
   PlayHistory.record(applicationContext,id)
  }
 }
 private fun restartAnalysis(){
  analysisJob?.cancel()
  analysis=null
  AudioFrames.clear()
  val player=engine?:return
  if(!player.isPlaying)return
  val uri=player.currentMediaItem?.localConfiguration?.uri?:return
  val next=TrackAnalysis(uri,player.currentPosition.coerceAtLeast(0))
  analysis=next
  analysisJob=scope.launch(Dispatchers.IO){analyseTrack(applicationContext,next)}
 }
 private val listener=object:Player.Listener{
  override fun onMediaItemTransition(mediaItem:MediaItem?,reason:Int){countedMediaId=null;countPlayingTrack();restartAnalysis()}
  override fun onPositionDiscontinuity(oldPosition:Player.PositionInfo,newPosition:Player.PositionInfo,reason:Int){
   if(reason==Player.DISCONTINUITY_REASON_SEEK||reason==Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT)restartAnalysis()
  }
  override fun onIsPlayingChanged(isPlaying:Boolean){
   if(isPlaying){countPlayingTrack();if(analysis==null)restartAnalysis()}
   else{analysisJob?.cancel();analysis=null;AudioFrames.clear()}
  }
 }
 override fun onCreate(){
  super.onCreate()
  PlayHistory.initialize(applicationContext)
  // Restore the standard Media3 audio output, without a custom renderer.
  val player=ExoPlayer.Builder(this).build()
  engine=player
  player.addListener(listener)
  session=MediaSession.Builder(this,player).build()
  scope.launch{
   PlaybackSleepTimer.deadline.collectLatest{deadline->
    if(deadline>0L){
     delay((deadline-System.currentTimeMillis()).coerceAtLeast(0L))
     if(PlaybackSleepTimer.deadline.value==deadline){
      player.pause()
      PlaybackSleepTimer.cancel()
     }
    }
   }
  }
  scope.launch{
   while(isActive){
    val current=analysis
    if(current!=null){
     val position=player.currentPosition.coerceAtLeast(0)
     current.playbackMs=position
     if(player.isPlaying){
      val frame=current.frames.floorEntry(position)?.takeIf{position-it.key<=300}
      if(frame!=null)AudioFrames.publish(frame.value)
     }
    }
    delay(35)
   }
  }
 }
 override fun onGetSession(controllerInfo:MediaSession.ControllerInfo):MediaSession?=session
 override fun onDestroy(){
  scope.cancel();analysis=null;AudioFrames.clear()
  engine?.removeListener(listener)
  session?.let{it.player.release();it.release()}
  engine=null;session=null
  super.onDestroy()
 }
}
