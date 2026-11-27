package com.technonkjjean.app
import android.content.Context
import android.media.AudioManager
import livekit.org.webrtc.*
import livekit.org.webrtc.audio.JavaAudioDeviceModule
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** Une PeerConnection audio par participant, avec une seule piste microphone locale partagée. */
internal class GroupCallWebRtcEngine(
    context:Context,
    additionalIceServers:List<PeerConnection.IceServer> = emptyList(),
    private val onSignal:(String,String,JSONObject)->Unit,
    private val onPeerState:(String,String)->Unit
) {
    private data class Peer(val pc:PeerConnection,@Volatile var remoteReady:Boolean=false,val pending:MutableList<IceCandidate> = mutableListOf())
    private val appContext = context.applicationContext
    private val peers=ConcurrentHashMap<String,Peer>()
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val previousAudioMode = audioManager.mode
    private val previousSpeakerphone = audioManager.isSpeakerphoneOn
    private var module:JavaAudioDeviceModule?=null
    private var factory:PeerConnectionFactory?=null
    private var source:AudioSource?=null
    private var track:AudioTrack?=null
    @Volatile private var released=false
    private val ice=buildList { add(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer());addAll(additionalIceServers) }
    init {
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        audioManager.isSpeakerphoneOn = true
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context.applicationContext).createInitializationOptions())
        module=JavaAudioDeviceModule.builder(context.applicationContext).setUseHardwareAcousticEchoCanceler(true).setUseHardwareNoiseSuppressor(true).createAudioDeviceModule()
        factory=PeerConnectionFactory.builder().setAudioDeviceModule(module).createPeerConnectionFactory()
        val f=factory?:error("Fabrique WebRTC indisponible.")
        source=f.createAudioSource(MediaConstraints())
        track=f.createAudioTrack("technonkjjean_group_audio",source).apply{setEnabled(true)}
    }
    fun peerIds()=peers.keys.toList()
    fun addPeer(id:String) {
        if(released||id.isBlank()||peers.containsKey(id))return
        val f=factory?:error("Fabrique WebRTC indisponible.")
        val pc=f.createPeerConnection(PeerConnection.RTCConfiguration(ice),object:PeerConnection.Observer {
            override fun onSignalingChange(s:PeerConnection.SignalingState)=Unit
            override fun onIceConnectionChange(s:PeerConnection.IceConnectionState){when(s){
                PeerConnection.IceConnectionState.CONNECTED,PeerConnection.IceConnectionState.COMPLETED->onPeerState(id,"connected")
                PeerConnection.IceConnectionState.CHECKING->onPeerState(id,"connecting")
                PeerConnection.IceConnectionState.DISCONNECTED->onPeerState(id,"disconnected")
                PeerConnection.IceConnectionState.FAILED->onPeerState(id,"failed")
                PeerConnection.IceConnectionState.CLOSED->onPeerState(id,"closed")
                else->Unit}}
            override fun onIceConnectionReceivingChange(b:Boolean)=Unit
            override fun onIceGatheringChange(s:PeerConnection.IceGatheringState)=Unit
            override fun onIceCandidate(c:IceCandidate){onSignal(id,"ice_candidate",JSONObject().put("sdp_mid",c.sdpMid).put("sdp_m_line_index",c.sdpMLineIndex).put("candidate",c.sdp))}
            override fun onIceCandidatesRemoved(a:Array<IceCandidate>)=Unit
            override fun onAddStream(s:MediaStream)=Unit
            override fun onRemoveStream(s:MediaStream)=Unit
            override fun onDataChannel(c:DataChannel){c.close();c.dispose()}
            override fun onRenegotiationNeeded()=Unit
            override fun onAddTrack(r:RtpReceiver,s:Array<MediaStream>)=Unit
            override fun onConnectionChange(s:PeerConnection.PeerConnectionState){when(s){
                PeerConnection.PeerConnectionState.CONNECTED->onPeerState(id,"connected")
                PeerConnection.PeerConnectionState.DISCONNECTED->onPeerState(id,"disconnected")
                PeerConnection.PeerConnectionState.FAILED->onPeerState(id,"failed")
                PeerConnection.PeerConnectionState.CLOSED->onPeerState(id,"closed")
                else->Unit}}
        })?:error("Création de connexion audio impossible.")
        peers[id]=Peer(pc)
        pc.addTrack(track?:error("Piste microphone absente."),listOf("technonkjjean-group-audio"))
        onPeerState(id,"created")
    }
    fun createOffer(id:String){val p=peers[id]?:error("Participant WebRTC inconnu.");p.pc.createOffer(observer(id,"offer"),MediaConstraints())}
    private fun createAnswer(id:String){peers[id]?.pc?.createAnswer(observer(id,"answer"),MediaConstraints())}
    private fun observer(id:String,type:String)=object:SdpObserver{
        override fun onCreateSuccess(d:SessionDescription){val p=peers[id]?:return;if(released)return
            p.pc.setLocalDescription(object:SdpObserver{
                override fun onCreateSuccess(d:SessionDescription)=Unit
                override fun onSetSuccess(){onSignal(id,type,JSONObject().put("sdp",d.description))}
                override fun onCreateFailure(e:String){onPeerState(id,"sdp_error:$e")}
                override fun onSetFailure(e:String){onPeerState(id,"sdp_set_error:$e")}
            },d)}
        override fun onSetSuccess()=Unit
        override fun onCreateFailure(e:String){onPeerState(id,"sdp_create_error:$e")}
        override fun onSetFailure(e:String){onPeerState(id,"sdp_set_error:$e")}
    }
    fun applyRemoteDescription(id:String,type:String,sdp:String){
        val p=peers[id]?:error("Participant WebRTC inconnu.")
        val t=when(type.lowercase()){"offer"->SessionDescription.Type.OFFER;"answer"->SessionDescription.Type.ANSWER;else->error("Type SDP inconnu.")}
        p.pc.setRemoteDescription(object:SdpObserver{
            override fun onCreateSuccess(d:SessionDescription)=Unit
            override fun onSetSuccess(){p.remoteReady=true;synchronized(p.pending){p.pending.forEach{p.pc.addIceCandidate(it)};p.pending.clear()}
                onPeerState(id,"remote_description_ready");if(t==SessionDescription.Type.OFFER)createAnswer(id)}
            override fun onCreateFailure(e:String){onPeerState(id,"remote_sdp_error:$e")}
            override fun onSetFailure(e:String){onPeerState(id,"remote_sdp_set_error:$e")}
        },SessionDescription(t,sdp))
    }
    fun addRemoteIceCandidate(id:String,mid:String?,line:Int,candidate:String){val p=peers[id]?:return;val c=IceCandidate(mid?:"0",line,candidate)
        if(p.remoteReady)p.pc.addIceCandidate(c)else synchronized(p.pending){p.pending.add(c)}}
    fun setMicrophoneEnabled(enabled:Boolean){track?.setEnabled(enabled)}
    fun removePeer(id:String){val p=peers.remove(id)?:return;runCatching{p.pc.close()};runCatching{p.pc.dispose()}}
    fun release(){if(released)return;released=true;peers.keys.toList().forEach{removePeer(it)}
        runCatching{track?.dispose()};track=null;runCatching{source?.dispose()};source=null
        runCatching{factory?.dispose()};factory=null;runCatching{module?.release()};module=null
        runCatching { audioManager.isSpeakerphoneOn = previousSpeakerphone }
        runCatching { audioManager.mode = previousAudioMode }
    }
}
