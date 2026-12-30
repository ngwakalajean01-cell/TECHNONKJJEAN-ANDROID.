package com.technonkjjean.app

import android.content.Context
import android.graphics.SurfaceTexture
import android.graphics.Matrix
import android.graphics.Color
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView

class TextureVideoView(context: Context) :
    TextureView(context), TextureView.SurfaceTextureListener {

    var player: MediaPlayer? = null
        private set

    private var videoUri: Uri? = null
    private var videoSurface: Surface? = null
    private var pendingPosition = 0
    private var shouldAutoPlay = false
    private var deferPreparation = false
    private var prepared = false
    private var videoWidth = 0
    private var videoHeight = 0
    private var renderingCallback: (() -> Unit)? = null
    private var errorCallback: ((String) -> Unit)? = null

    init {
        surfaceTextureListener = this
        setBackgroundColor(Color.BLACK)
        isClickable = true
        contentDescription = "Vidéo. Touchez pour lire ou mettre en pause."
        setOnClickListener { togglePlayback() }
    }

    private fun updateVideoTransform() {
        if (width <= 0 || height <= 0 || videoWidth <= 0 || videoHeight <= 0) {
            return
        }

        val videoRatio = videoWidth.toFloat() / videoHeight.toFloat()
        val viewRatio = width.toFloat() / height.toFloat()

        var scaleX = 1f
        var scaleY = 1f

        if (videoRatio > viewRatio) {
            scaleY = viewRatio / videoRatio
        } else {
            scaleX = videoRatio / viewRatio
        }

        val matrix = Matrix().apply {
            setScale(scaleX, scaleY, width / 2f, height / 2f)
        }

        setTransform(matrix)
    }

    fun load(
        uri: Uri,
        position: Int = 0,
        autoPlay: Boolean = false,
        deferPreparation: Boolean = false,
        onRenderingStart: (() -> Unit)? = null,
        onError: ((String) -> Unit)? = null
    ) {
        if (videoUri == uri && player != null) {
            this.deferPreparation = deferPreparation
            if (autoPlay) {
                startPlayback()
            } else {
                pausePlayback()
            }
            return
        }

        releasePlayer()
        videoUri = uri
        pendingPosition = position
        shouldAutoPlay = autoPlay
        this.deferPreparation = deferPreparation
        renderingCallback = onRenderingStart
        errorCallback = onError

        if (isAvailable && !deferPreparation) {
            surfaceTexture?.let { prepareVideo(it) }
        }
    }

    private fun prepareVideo(texture: SurfaceTexture) {
        val uri = videoUri ?: return
        releasePlayer()

        try {
            val media = MediaPlayer()
            player = media
            videoSurface = Surface(texture)
            media.setSurface(videoSurface)

            media.setOnPreparedListener { ready ->
                if (player !== ready) return@setOnPreparedListener
                try {
                    prepared = true
                    videoWidth = ready.videoWidth
                    videoHeight = ready.videoHeight
                    updateVideoTransform()
                    if (pendingPosition > 0) {
                        ready.seekTo(pendingPosition)
                        pendingPosition = 0
                    }
                    if (shouldAutoPlay) {
                        ready.start()
                    }
                } catch (error: Exception) {
                    errorCallback?.invoke(
                        error.message ?: "Impossible de démarrer la vidéo."
                    )
                    releasePlayer()
                }
            }

            media.setOnInfoListener { source, what, _ ->
                if (
                    player === source &&
                    what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START
                ) {
                    renderingCallback?.invoke()
                }
                false
            }

            media.setOnErrorListener { source, what, extra ->
                if (player === source) {
                    errorCallback?.invoke(
                        "Erreur de lecture vidéo ($what/$extra)"
                    )
                    releasePlayer()
                }
                true
            }

            media.setDataSource(context, uri)
            media.prepareAsync()
        } catch (e: Exception) {
            errorCallback?.invoke(
                e.message ?: "Impossible de charger la vidéo."
            )
            releasePlayer()
        }
    }

    fun pausePlayback() {
        shouldAutoPlay = false
        try {
            if (prepared && player?.isPlaying == true) {
                player?.pause()
            }
        } catch (_: Exception) {
        }
    }

    fun startPlayback() {
        shouldAutoPlay = true
        if (player == null && isAvailable && videoUri != null) {
            deferPreparation = false
            surfaceTexture?.let { prepareVideo(it) }
            return
        }
        try {
            if (prepared && player != null && player?.isPlaying == false) {
                player?.start()
            }
        } catch (_: Exception) {
        }
    }

    fun seekTo(position: Int) {
        pendingPosition = position.coerceAtLeast(0)
        try {
            if (prepared) {
                player?.seekTo(pendingPosition)
                pendingPosition = 0
            }
        } catch (_: Exception) {
        }
    }

    fun togglePlayback() {
        if (player?.isPlaying == true) {
            pausePlayback()
        } else {
            startPlayback()
        }
    }

    fun releaseForFullscreen() {
        try {
            if (prepared) {
                pendingPosition = player?.currentPosition ?: pendingPosition
            }
        } catch (_: Exception) {
        }
        shouldAutoPlay = false
        releasePlayer()
    }

    fun stopPlayback() {
        videoUri = null
        pendingPosition = 0
        shouldAutoPlay = false
        deferPreparation = false
        releasePlayer()
    }

    private fun releasePlayer() {
        prepared = false
        videoWidth = 0
        videoHeight = 0
        setTransform(Matrix())

        val oldPlayer = player
        player = null

        try {
            oldPlayer?.setOnPreparedListener(null)
            oldPlayer?.setOnInfoListener(null)
            oldPlayer?.setOnErrorListener(null)
            oldPlayer?.release()
        } catch (_: Exception) {
        }

        try {
            videoSurface?.release()
        } catch (_: Exception) {
        }
        videoSurface = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (isAvailable && videoUri != null && player == null && !deferPreparation) {
            surfaceTexture?.let { prepareVideo(it) }
        }
    }

    override fun onDetachedFromWindow() {
        pausePlayback()
        releasePlayer()
        super.onDetachedFromWindow()
    }

    override fun onSurfaceTextureAvailable(
        surface: SurfaceTexture,
        width: Int,
        height: Int
    ) {
        if (videoUri != null && player == null && !deferPreparation) {
            prepareVideo(surface)
        }
    }

    override fun onSurfaceTextureSizeChanged(
        surface: SurfaceTexture,
        width: Int,
        height: Int
    ) {
        updateVideoTransform()
    }

    override fun onSizeChanged(
        width: Int,
        height: Int,
        oldWidth: Int,
        oldHeight: Int
    ) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        updateVideoTransform()
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        releasePlayer()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
}
