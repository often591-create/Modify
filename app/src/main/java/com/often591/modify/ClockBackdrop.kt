package com.often591.modify

import android.graphics.*
import android.media.MediaPlayer
import android.net.Uri
import android.os.*
import android.view.*
import android.widget.*
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.math.*

/** One private, replaceable background. No media library permission or retained provider grant. */
internal class ClockBackdrop(private val host: ClockActivity, private val layer: FrameLayout) {
    private val main = Handler(Looper.getMainLooper())
    private val folder = host.noBackupFilesDir
    private val file = File(folder, "desk-clock-media")
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var active = false
    private var generation = 0
    private val tones = arrayOfNulls<Boolean>(3)
    private val stage get() = layer.parent as ClockStage
    private val xy = IntArray(2)
    private var cropRect: Rect? = null
    private val digits by lazy { listOf("clock.time","clock.date","clock.zone").map { stage.findViewWithTag<View>(it) } }
    private var pendingUri: Uri? = null
    private var pendingVideo = false
    private val sample by lazy { Bitmap.createBitmap(20, 12, Bitmap.Config.ARGB_8888) }

    companion object {
        private val io = Executors.newSingleThreadExecutor()
        private const val LIMIT = 512L * 1024 * 1024

        private fun decode(path: File): Bitmap {
            if (Build.VERSION.SDK_INT >= 28) {
                return ImageDecoder.decodeBitmap(ImageDecoder.createSource(path)) { decoder, info, _ ->
                    val largest = max(info.size.width, info.size.height)
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    if (largest > 2560) decoder.setTargetSampleSize((largest + 2559) / 2560)
                }
            }
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path.path, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) throw IOException()
            opts.inJustDecodeBounds = false
            while (max(opts.outWidth, opts.outHeight) / opts.inSampleSize > 2560) opts.inSampleSize *= 2
            val bitmap = BitmapFactory.decodeFile(path.path, opts) ?: throw IOException()
            val exif = runCatching { android.media.ExifInterface(path.path).getAttributeInt("Orientation",1) }.getOrDefault(1)
            val transform = Matrix()
            if (exif in listOf(3,4)) transform.setRotate(180f)
            if (exif in listOf(5,6)) transform.setRotate(90f)
            if (exif in listOf(7,8)) transform.setRotate(270f)
            if (exif in listOf(2,4,5,7)) transform.postScale(-1f,1f)
            return Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,transform,true)
        }

        private fun validateVideo(path: File) {
            val probe = MediaPlayer()
            try {
                FileInputStream(path).use { probe.setDataSource(it.fd) }
                probe.prepare()
                if (probe.videoWidth <= 0 || probe.videoHeight <= 0 || probe.duration <= 0) throw IOException()
            } finally { probe.release() }
        }
    }

    fun resume() {
        active = true
        load(pendingUri, pendingVideo)
        pendingUri = null
    }

    fun pause() {
        active = false
        generation++
        release()
        host.ink(null)
    }

    private fun releasePlayer() {
        main.removeCallbacks(poll)
        player?.release()
        player = null
        surface?.release()
        surface = null
        cropRect = null
    }

    private fun release() {
        releasePlayer()
        layer.removeAllViews()
        tones.fill(null)
        stage.tintCorners { false }
    }

    fun clear() {
        generation++
        release()
        host.ink(null)
        io.execute { file.delete() }
    }

    fun load(uri: Uri?, video: Boolean) {
        if (!active) {
            pendingUri = uri
            pendingVideo = video
            return
        }
        val id = ++generation
        val app = host.applicationContext
        io.execute {
            var tmp: File? = null
            var decoded: Bitmap? = null
            try {
                if (uri != null) {
                    require(uri.scheme == "content" && uri.authority?.startsWith(app.packageName) == false)
                    val pending = File.createTempFile("clock", ".tmp", app.cacheDir)
                    tmp = pending
                    val input = app.contentResolver.openInputStream(uri) ?: throw IOException()
                    input.use { src ->
                        pending.outputStream().use { out ->
                            val buf = ByteArray(65536)
                            var total = 0L
                            while (true) {
                                val n = src.read(buf)
                                if (n < 0) break
                                total += n
                                if (n == 0 || total > LIMIT) throw IOException()
                                out.write(buf, 0, n)
                            }
                        }
                    }
                    if (video) validateVideo(pending) else decoded = decode(pending)
                    android.system.Os.rename(pending.path,file.path)
                }
                if (!file.exists()) return@execute
                val bitmap = if (uri != null) decoded else try { decode(file) } catch (_: IOException) { null }
                main.post {
                    if (!active || id != generation) return@post
                    release()
                    if (bitmap != null) showPhoto(bitmap) else showMovie()
                }
            } catch (_: Exception) {
                main.post { if (active && id == generation) {
                    error()
                    if (uri != null) load(null,false)
                } }
            } finally { tmp?.delete() }
        }
    }

    private fun error() {
        Toast.makeText(host,R.string.clock_media_error,Toast.LENGTH_LONG).show()
    }

    private fun showPhoto(bitmap: Bitmap) {
        val view = ImageView(host)
        view.scaleType = ImageView.ScaleType.CENTER_CROP
        view.setImageBitmap(bitmap)
        layer.addView(view)
        view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (view.width > 0 && view.height > 0) {
                val canvas = Canvas(sample)
                canvas.drawColor(Color.BLACK)
                canvas.scale(20f/view.width,12f/view.height)
                view.draw(canvas)
                view.post { if(active && view.parent===layer)contrast() }
            }
        }
    }

    private fun showMovie() {
        val texture = TextureView(host)
        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            private var awaitingFrame = false
            override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) {
                if (!active || texture.parent != layer) return
                val output = Surface(t)
                surface = output
                val p = MediaPlayer()
                player = p
                try {
                    p.setSurface(output)
                    p.setVolume(0f,0f)
                    p.isLooping = true
                    p.setOnErrorListener { _,_,_ -> failed(p); true }
                    p.setOnPreparedListener {
                        if (player === p && active) {
                            crop(texture,p)
                            awaitingFrame = true
                            p.start()
                        }
                    }
                    FileInputStream(file).use { p.setDataSource(it.fd) }
                    p.prepareAsync()
                } catch (_: Exception) { failed(p) }
            }
            override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) {
                player?.let { crop(texture,it) }
            }
            override fun onSurfaceTextureUpdated(t: SurfaceTexture) {
                if (!awaitingFrame || !active || surface?.isValid != true || texture.parent !== layer) return
                awaitingFrame = false
                poll.retries = 0
                poll.run()
            }
            override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean {
                awaitingFrame = false
                if (texture.parent === layer) releasePlayer()
                return true
            }
        }
        layer.addView(texture)
    }

    private fun failed(p: MediaPlayer) {
        if (player != p) return
        release()
        host.ink(null)
        error()
    }

    private fun crop(view: TextureView,p: MediaPlayer) {
        if (p.videoHeight <= 0 || p.videoWidth <= 0 || view.width <= 0 || view.height <= 0) return
        val ratio = (p.videoWidth.toFloat()/p.videoHeight) / (view.width.toFloat()/view.height)
        // PixelCopy reads the producer buffer, before TextureView applies its centre crop.
        val x = ((p.videoWidth - p.videoWidth/max(1f,ratio))/2).toInt()
        val y = ((p.videoHeight - p.videoHeight/max(1f,1f/ratio))/2).toInt()
        cropRect = Rect(x,y,p.videoWidth-x,p.videoHeight-y)
        view.setTransform(Matrix().apply {
            setScale(max(1f,ratio),max(1f,1f/ratio),view.width/2f,view.height/2f)
        })
    }

    private val poll = object : Runnable {
        var retries = 0
        override fun run() {
            val src = surface ?: return
            if (!active || !src.isValid) return
            fun finish(result: Int) {
                if (!active || src !== surface) return
                if (result == PixelCopy.SUCCESS) contrast()
                // Only retry missing frames in a short burst. Keep steady sampling at 1 Hz.
                val delay = if (result == PixelCopy.ERROR_SOURCE_NO_DATA && retries < 3)
                    32L shl retries++
                else {
                    retries = 0
                    1000L
                }
                main.postDelayed(this, delay)
            }
            try {
                PixelCopy.request(src, cropRect, sample, { finish(it) }, main)
            } catch (_: IllegalArgumentException) {
                finish(PixelCopy.ERROR_SOURCE_INVALID)
            }
        }
    }

    private fun light(view: View, previous: Boolean?): Boolean {
        view.getLocationInWindow(xy)
        val row = ((xy[1]+view.height/2)*sample.height/layer.height).coerceIn(0,sample.height-1)
        val width = if(view is TextView) view.layout?.getLineWidth(0)?.toInt() ?: view.width else view.width
        val center = if(view is TextView && view !== digits[0]) view.paddingLeft+width/2 else view.width/2
        val col = ((xy[0]+center)*sample.width/layer.width).coerceIn(0,sample.width-1)
        val dx = max(1,width*sample.width/(2*layer.width))
        val dy = if (view === digits[0]) (view.height*4/layer.height).coerceIn(0,3) else 0
        var total = 0
        var count = 0
        for (y in max(0,row-dy)..min(sample.height-1,row+dy))
            for (x in max(0,col-dx)..min(sample.width-1,col+dx)) {
                val c = sample.getPixel(x,y)
                total += 54*Color.red(c)+183*Color.green(c)+19*Color.blue(c)
                count++
            }
        return total / (256*count) > when(previous) { true -> 108; false -> 146; null -> 127 }
    }

    private fun contrast() {
        if(layer.width==0||layer.height==0)return
        var changed=false
        for ((i,v) in digits.withIndex()) {
            val tone=if(v.isShown)light(v,tones[i]) else tones[0]
            if(tones[i]!=tone){tones[i]=tone;changed=true}
        }
        if(changed)host.inks(tones[0],tones[1],tones[2])
        stage.tintCorners { light(it,null) }
    }
}
