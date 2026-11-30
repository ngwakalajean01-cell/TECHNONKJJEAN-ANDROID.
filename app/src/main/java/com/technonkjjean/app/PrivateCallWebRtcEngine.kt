package com.technonkjjean.app

import android.content.Context
import org.json.JSONObject
import livekit.org.webrtc.AudioSource
import livekit.org.webrtc.AudioTrack
import livekit.org.webrtc.Camera2Enumerator
import livekit.org.webrtc.CameraVideoCapturer
import livekit.org.webrtc.DefaultVideoDecoderFactory
import livekit.org.webrtc.DefaultVideoEncoderFactory
import livekit.org.webrtc.EglBase
import livekit.org.webrtc.IceCandidate
import livekit.org.webrtc.MediaConstraints
import livekit.org.webrtc.PeerConnection
import livekit.org.webrtc.PeerConnectionFactory
import livekit.org.webrtc.SdpObserver
import livekit.org.webrtc.SessionDescription
import livekit.org.webrtc.SurfaceTextureHelper
import livekit.org.webrtc.VideoSource
import livekit.org.webrtc.VideoTrack
import livekit.org.webrtc.audio.JavaAudioDeviceModule

/**
 * Moteur WebRTC des appels privés TECHNONKJJEAN.
 *
 * La signalisation (offre, réponse et candidats ICE) est transmise
 * à la couche Supabase par les callbacks fournis à la création.
 *
 * Aucun accès à l'enregistrement des messages vocaux.
 */
internal class PrivateCallWebRtcEngine(
    context: Context,
    private val callType: String,
    private val onSignal: (String, JSONObject) -> Unit,
    private val onState: (String) -> Unit,
    private val onRemoteVideo: (VideoTrack?) -> Unit,
    additionalIceServers: List<PeerConnection.IceServer> = emptyList()
) {
    private val appContext = context.applicationContext
    private val isVideoCall = callType.equals("video", ignoreCase = true)

    private var audioModule: JavaAudioDeviceModule? = null
    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null

    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null

    private var eglBase: EglBase? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var cameraCapturer: CameraVideoCapturer? = null

    @Volatile
    private var remoteDescriptionReady = false

    private val pendingIceCandidates =
        mutableListOf<IceCandidate>()

    @Volatile
    private var released = false

    private val iceServers: List<PeerConnection.IceServer> =
        buildList {
            add(
                PeerConnection.IceServer.builder(
                    "stun:stun.l.google.com:19302"
                ).createIceServer()
            )
            addAll(additionalIceServers)
        }

    val localVideo: VideoTrack?
        get() = localVideoTrack

    init {
        require(callType == "audio" || callType == "video") {
            "Type d'appel invalide."
        }

        initializeWebRtc()
    }

    private fun initializeWebRtc() {
        try {
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions
                    .builder(appContext)
                    .createInitializationOptions()
            )

            audioModule = JavaAudioDeviceModule
                .builder(appContext)
                .setUseHardwareAcousticEchoCanceler(true)
                .setUseHardwareNoiseSuppressor(true)
                .createAudioDeviceModule()

            val builder = PeerConnectionFactory.builder()
                .setAudioDeviceModule(audioModule)

            if (isVideoCall) {
                eglBase = EglBase.create()

                builder
                    .setVideoEncoderFactory(
                        DefaultVideoEncoderFactory(
                            eglBase!!.eglBaseContext,
                            true,
                            true
                        )
                    )
                    .setVideoDecoderFactory(
                        DefaultVideoDecoderFactory(
                            eglBase!!.eglBaseContext
                        )
                    )
            }

            factory = builder.createPeerConnectionFactory()

            createLocalAudio()

            if (isVideoCall) {
                createLocalVideo()
            }

            createPeerConnection()

            onState("ready")
        } catch (error: Exception) {
            release()
            onState(
                "error:${error.message ?: "Initialisation WebRTC impossible"}"
            )
            throw error
        }
    }

    private fun createLocalAudio() {
        val currentFactory = factory
            ?: throw IllegalStateException("Moteur WebRTC indisponible.")

        audioSource = currentFactory.createAudioSource(
            MediaConstraints()
        )

        localAudioTrack = currentFactory.createAudioTrack(
            "technonkjjean_private_audio",
            audioSource
        )

        localAudioTrack?.setEnabled(true)
    }

    private fun createLocalVideo() {
        val currentFactory = factory
            ?: throw IllegalStateException("Moteur WebRTC indisponible.")

        val currentEgl = eglBase
            ?: throw IllegalStateException("Moteur vidéo indisponible.")

        val enumerator = Camera2Enumerator(appContext)
        val cameraNames = enumerator.deviceNames

        if (cameraNames.isEmpty()) {
            throw IllegalStateException("Aucune caméra disponible.")
        }

        val selectedCamera =
            cameraNames.firstOrNull {
                enumerator.isFrontFacing(it)
            } ?: cameraNames.first()

        cameraCapturer = enumerator.createCapturer(
            selectedCamera,
            object : CameraVideoCapturer.CameraEventsHandler {
                override fun onCameraError(errorDescription: String) {
                    onState("camera_error:$errorDescription")
                }

                override fun onCameraDisconnected() {
                    onState("camera_disconnected")
                }

                override fun onCameraFreezed(errorDescription: String) {
                    onState("camera_frozen:$errorDescription")
                }

                override fun onCameraOpening(cameraName: String) {
                    onState("camera_opening")
                }

                override fun onFirstFrameAvailable() {
                    onState("camera_ready")
                }

                override fun onCameraClosed() {
                    onState("camera_closed")
                }
            }
        ) ?: throw IllegalStateException(
            "Impossible d'ouvrir la caméra."
        )

        surfaceTextureHelper = SurfaceTextureHelper.create(
            "TECHNONKJJEAN-PrivateCall",
            currentEgl.eglBaseContext
        ) ?: throw IllegalStateException(
            "Initialisation de la caméra impossible."
        )

        videoSource = currentFactory.createVideoSource(false)

        cameraCapturer?.initialize(
            surfaceTextureHelper,
            appContext,
            videoSource!!.capturerObserver
        )

        cameraCapturer?.startCapture(640, 480, 24)

        localVideoTrack = currentFactory.createVideoTrack(
            "technonkjjean_private_video",
            videoSource!!
        )

        localVideoTrack?.setEnabled(true)
    }

    private fun createPeerConnection() {
        val currentFactory = factory
            ?: throw IllegalStateException("Moteur WebRTC indisponible.")

        val configuration = PeerConnection.RTCConfiguration(
            iceServers
        )

        peerConnection = currentFactory.createPeerConnection(
            configuration,
            object : PeerConnection.Observer {

                override fun onSignalingChange(
                    state: PeerConnection.SignalingState
                ) {
                    onState("signaling:${state.name}")
                }

                override fun onIceConnectionChange(
                    state: PeerConnection.IceConnectionState
                ) {
                    when (state) {
                        PeerConnection.IceConnectionState.CONNECTED,
                        PeerConnection.IceConnectionState.COMPLETED -> {
                            onState("connected")
                        }

                        PeerConnection.IceConnectionState.CHECKING -> {
                            onState("connecting")
                        }

                        PeerConnection.IceConnectionState.DISCONNECTED -> {
                            onState("disconnected")
                        }

                        PeerConnection.IceConnectionState.FAILED -> {
                            onState("failed")
                        }

                        PeerConnection.IceConnectionState.CLOSED -> {
                            onState("closed")
                        }

                        else -> {
                            onState("ice:${state.name}")
                        }
                    }
                }

                override fun onIceConnectionReceivingChange(
                    receiving: Boolean
                ) {
                    onState(
                        if (receiving) {
                            "receiving"
                        } else {
                            "not_receiving"
                        }
                    )
                }

                override fun onIceGatheringChange(
                    state: PeerConnection.IceGatheringState
                ) {
                    onState("ice_gathering:${state.name}")

                    if (
                        state ==
                        PeerConnection.IceGatheringState.COMPLETE
                    ) {
                        onSignal(
                            "ice_complete",
                            JSONObject()
                        )
                    }
                }

                override fun onIceCandidate(candidate: IceCandidate) {
                    val payload = JSONObject()
                        .put("sdp_mid", candidate.sdpMid)
                        .put("sdp_m_line_index", candidate.sdpMLineIndex)
                        .put("candidate", candidate.sdp)

                    onSignal("ice", payload)
                }

                override fun onIceCandidatesRemoved(
                    candidates: Array<IceCandidate>
                ) {
                    // Les candidats supprimés ne sont pas retransmis.
                }

                override fun onAddStream(
                    stream: livekit.org.webrtc.MediaStream
                ) {
                    stream.videoTracks.firstOrNull()?.let {
                        onRemoteVideo(it)
                    }
                }

                override fun onRemoveStream(
                    stream: livekit.org.webrtc.MediaStream
                ) {
                    onRemoteVideo(null)
                }

                override fun onDataChannel(
                    channel: livekit.org.webrtc.DataChannel
                ) {
                    channel.close()
                    channel.dispose()
                }

                override fun onRenegotiationNeeded() {
                    onState("renegotiation_needed")
                }

                override fun onAddTrack(
                    receiver: livekit.org.webrtc.RtpReceiver,
                    mediaStreams: Array<livekit.org.webrtc.MediaStream>
                ) {
                    val track = receiver.track()

                    if (track is VideoTrack) {
                        track.setEnabled(true)
                        onRemoteVideo(track)
                    }
                }

                override fun onTrack(
                    transceiver: livekit.org.webrtc.RtpTransceiver
                ) {
                    val track = transceiver.receiver.track()
                    if (track is VideoTrack) {
                        track.setEnabled(true)
                        onRemoteVideo(track)
                    }
                }

                override fun onConnectionChange(
                    state: PeerConnection.PeerConnectionState
                ) {
                    onState("peer:${state.name.lowercase()}")
                }
            }
        ) ?: throw IllegalStateException(
            "Création de la connexion WebRTC impossible."
        )

        val connection = peerConnection!!

        localAudioTrack?.let {
            connection.addTrack(
                it,
                listOf("technonkjjean-private-call")
            )
        }

        localVideoTrack?.let {
            connection.addTrack(
                it,
                listOf("technonkjjean-private-call")
            )
        }
    }

    val eglContext: EglBase.Context?
        get() = eglBase?.eglBaseContext

    fun createOffer() {
        val connection = peerConnection
            ?: throw IllegalStateException("Connexion indisponible.")

        connection.createOffer(
            createDescriptionObserver("offer"),
            MediaConstraints()
        )
    }

    fun createAnswer() {
        val connection = peerConnection
            ?: throw IllegalStateException("Connexion indisponible.")

        if (!remoteDescriptionReady) {
            throw IllegalStateException(
                "L'offre distante doit être appliquée avant la réponse."
            )
        }

        connection.createAnswer(
            createDescriptionObserver("answer"),
            MediaConstraints()
        )
    }

    private fun createDescriptionObserver(
        signalType: String
    ): SdpObserver {
        return object : SdpObserver {
            override fun onCreateSuccess(
                description: SessionDescription
            ) {
                val connection = peerConnection

                if (connection == null || released) {
                    return
                }

                connection.setLocalDescription(
                    object : SdpObserver {
                        override fun onCreateSuccess(
                            description: SessionDescription
                        ) = Unit

                        override fun onSetSuccess() {
                            onSignal(
                                signalType,
                                JSONObject().put(
                                    "sdp",
                                    description.description
                                )
                            )
                        }

                        override fun onCreateFailure(error: String) {
                            onState("sdp_error:$error")
                        }

                        override fun onSetFailure(error: String) {
                            onState("sdp_set_error:$error")
                        }
                    },
                    description
                )
            }

            override fun onSetSuccess() = Unit

            override fun onCreateFailure(error: String) {
                onState("sdp_create_error:$error")
            }

            override fun onSetFailure(error: String) {
                onState("sdp_set_error:$error")
            }
        }
    }

    fun applyRemoteDescription(
        signalType: String,
        sdp: String
    ) {
        val connection = peerConnection
            ?: throw IllegalStateException("Connexion indisponible.")

        val descriptionType = when (signalType.lowercase()) {
            "offer" -> SessionDescription.Type.OFFER
            "answer" -> SessionDescription.Type.ANSWER
            else -> throw IllegalArgumentException(
                "Type SDP inconnu."
            )
        }

        val description = SessionDescription(
            descriptionType,
            sdp
        )

        connection.setRemoteDescription(
            object : SdpObserver {
                override fun onCreateSuccess(
                    description: SessionDescription
                ) = Unit

                override fun onSetSuccess() {
                    remoteDescriptionReady = true

                    synchronized(pendingIceCandidates) {
                        pendingIceCandidates.forEach {
                            connection.addIceCandidate(it)
                        }
                        pendingIceCandidates.clear()
                    }

                    onState("remote_description_ready")
                }

                override fun onCreateFailure(error: String) {
                    onState("remote_sdp_error:$error")
                }

                override fun onSetFailure(error: String) {
                    onState("remote_sdp_set_error:$error")
                }
            },
            description
        )
    }

    fun addRemoteIceCandidate(
        sdpMid: String?,
        sdpMLineIndex: Int,
        candidate: String
    ) {
        val connection = peerConnection
            ?: throw IllegalStateException("Connexion indisponible.")

        val iceCandidate = IceCandidate(
            sdpMid ?: "0",
            sdpMLineIndex,
            candidate
        )

        if (remoteDescriptionReady) {
            connection.addIceCandidate(iceCandidate)
        } else {
            synchronized(pendingIceCandidates) {
                pendingIceCandidates.add(iceCandidate)
            }
        }
    }

    fun setMicrophoneEnabled(enabled: Boolean) {
        localAudioTrack?.setEnabled(enabled)
    }

    fun setCameraEnabled(enabled: Boolean) {
        localVideoTrack?.setEnabled(enabled)
    }

    fun switchCamera() {
        cameraCapturer?.switchCamera(
            object : CameraVideoCapturer.CameraSwitchHandler {
                override fun onCameraSwitchDone(
                    isFrontCamera: Boolean
                ) {
                    onState(
                        if (isFrontCamera) {
                            "front_camera"
                        } else {
                            "back_camera"
                        }
                    )
                }

                override fun onCameraSwitchError(errorDescription: String) {
                    onState("camera_switch_error:$errorDescription")
                }
            }
        )
    }

    fun release() {
        if (released) return
        released = true

        try {
            cameraCapturer?.stopCapture()
        } catch (_: Exception) {
        }

        try {
            cameraCapturer?.dispose()
        } catch (_: Exception) {
        }
        cameraCapturer = null

        try {
            localVideoTrack?.dispose()
        } catch (_: Exception) {
        }
        localVideoTrack = null

        try {
            videoSource?.dispose()
        } catch (_: Exception) {
        }
        videoSource = null

        try {
            surfaceTextureHelper?.dispose()
        } catch (_: Exception) {
        }
        surfaceTextureHelper = null

        try {
            localAudioTrack?.dispose()
        } catch (_: Exception) {
        }
        localAudioTrack = null

        try {
            audioSource?.dispose()
        } catch (_: Exception) {
        }
        audioSource = null

        try {
            peerConnection?.close()
            peerConnection?.dispose()
        } catch (_: Exception) {
        }
        peerConnection = null

        try {
            factory?.dispose()
        } catch (_: Exception) {
        }
        factory = null

        try {
            audioModule?.release()
        } catch (_: Exception) {
        }
        audioModule = null

        try {
            eglBase?.release()
        } catch (_: Exception) {
        }
        eglBase = null

        synchronized(pendingIceCandidates) {
            pendingIceCandidates.clear()
        }

        onRemoteVideo(null)
        onState("released")
    }
}
