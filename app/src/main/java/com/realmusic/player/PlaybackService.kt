package com.realmusic.player
import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

internal data class AudioFrame(val waveform:ByteArray=ByteArray(0),val bands:FloatArray=FloatArray(20))
internal object AudioFrames {
 private val mutable=MutableStateFlow(AudioFrame())
 val frames=mutable.asStateFlow()
 fun publish(frame:AudioFrame){mutable.value=frame}
 fun clear(){mutable.value=AudioFrame()}
}

// Pass PCM unchanged to the audio output and analyse only this app's decoded track.
// The window contains actual sample data, not a synthetic animation or microphone input.
@UnstableApi
private class SpectrumProcessor:BaseAudioProcessor(){
 private val n=2048
 private val mono=DoubleArray(n)
 private val real=DoubleArray(n)
 private val imag=DoubleArray(n)
 private val window=DoubleArray(n){.5-.5*cos(2*PI*it/(n-1))}
 private var cursor=0
 private val levels=FloatArray(20)
 override fun onConfigure(inputAudioFormat:AudioProcessor.AudioFormat):AudioProcessor.AudioFormat =
  if(inputAudioFormat.encoding==C.ENCODING_PCM_16BIT)inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET
 override fun queueInput(inputBuffer:ByteBuffer){
  val byteCount=inputBuffer.remaining()
  val read=inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
  val channels=inputAudioFormat.channelCount.coerceAtLeast(1)
  while(read.remaining()>=channels*2){
   var value=0.0
   repeat(channels){value+=read.short.toDouble()/32768.0}
   mono[cursor++]=value/channels
   if(cursor==n){
    analyse(inputAudioFormat.sampleRate)
    // 50% overlap: new spectrum about every 21 ms at 48 kHz.
    mono.copyInto(mono,0,n/2,n)
    cursor=n/2
   }
  }
  val output=replaceOutputBuffer(byteCount)
  output.put(inputBuffer)
  output.flip()
 }
 private fun analyse(rate:Int){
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
  AudioFrames.publish(AudioFrame(waveform,levels.copyOf()))
 }
 override fun onFlush(){cursor=0;levels.fill(0f);AudioFrames.clear()}
 override fun onReset(){cursor=0;levels.fill(0f);AudioFrames.clear()}
}

@UnstableApi
class PlaybackService: MediaSessionService() {
 private var session: MediaSession? = null
 override fun onCreate() {
  super.onCreate()
  val renderer=object:DefaultRenderersFactory(this){
   override fun buildAudioSink(context:Context,enableFloatOutput:Boolean,enableAudioTrackPlaybackParams:Boolean):AudioSink =
    DefaultAudioSink.Builder(context).setEnableFloatOutput(false)
     .setAudioProcessors(arrayOf<AudioProcessor>(SpectrumProcessor())).build()
  }
  session=MediaSession.Builder(this,ExoPlayer.Builder(this,renderer).build()).build()
 }
 override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session
 override fun onDestroy() { session?.let { it.player.release(); it.release() }; session=null; AudioFrames.clear(); super.onDestroy() }
}
