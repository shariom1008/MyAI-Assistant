package com.example.myaiassistant

import android.app.AlertDialog
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.InputType
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.Spannable
import android.view.Gravity
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.io.File
import java.util.Locale
import com.google.common.collect.ImmutableList
import androidx.media3.common.OverlaySettings
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.common.util.Size
import androidx.media3.effect.Presentation

@OptIn(UnstableApi::class)
class YouTubeStudioActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    private val bg = Color.rgb(9, 13, 29)
    private val panel = Color.rgb(20, 27, 48)
    private val cyan = Color.rgb(0, 220, 255)
    private val white = Color.WHITE

    private lateinit var root: LinearLayout
    private lateinit var playerView: PlayerView
    private lateinit var scriptInput: EditText
    private lateinit var status: TextView
    private lateinit var timeline: LinearLayout
    private lateinit var tts: TextToSpeech
    private lateinit var exportProgress: ProgressBar
    private lateinit var exportProgressText: TextView

    private var player: ExoPlayer? = null
    private var transformer: Transformer? = null
    private var videoUri: Uri? = null
    private var musicUri: Uri? = null
    private var voiceUri: Uri? = null
    private var imageOverlayUri: Uri? = null
    private var pipVideoUri: Uri? = null
private var pipScale = 0.30f
private var pipPosition = "Bottom Right"

private val pipVideoPicker =
    registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) { }

            pipVideoUri = uri
            refreshTimeline()
            setStatus("PIP video imported")
        }
    }
    private var overlayText = ""
    private var selectedFilter = "Original"
    private var exporting = false
    private var exportFile: File? = null

    private var videoVolume = 1f
    private var voiceVolume = 1f
    private var musicVolume = 0.25f

    // Narration-only voice processing controls.
    private var voiceBassDb = 0f
    private var voiceMidDb = 0f
    private var voiceTrebleDb = 0f
    private var voiceCompressorAmount = 0.55f
    private var voiceEnhancementEnabled = true

    private data class VideoClip(
        val id: Long,
        val uri: Uri,
        val title: String,
        val durationMs: Long,
        var trimStartMs: Long = 0L,
        var trimEndMs: Long = durationMs
    )

    private data class Scene(
        var title: String,
        var narration: String,
        var visual: String = "",
        var clip: Uri? = null,
        var trimStartMs: Long = 0L,
        var trimEndMs: Long = 0L
    )

    private val videoClips = mutableListOf<VideoClip>()
    private val scenes = mutableListOf<Scene>()
    private val exportHandler = Handler(Looper.getMainLooper())
    private val progressHolder = ProgressHolder()

    private val progressRunnable = object : Runnable {
        override fun run() {
            val current = transformer ?: return
            try {
                val state = current.getProgress(progressHolder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    exportProgress.progress = progressHolder.progress
                    exportProgressText.text = "Exporting: ${progressHolder.progress}%"
                }
                if (exporting && state != Transformer.PROGRESS_STATE_NOT_STARTED) {
                    exportHandler.postDelayed(this, 500)
                }
            } catch (e: Exception) {
                setStatus("Progress error: ${e.message}")
            }
        }
    }

    private val videoPicker =
        registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
            var imported = 0
            uris.forEach { uri ->
                try {
                    val retriever = MediaMetadataRetriever()
                    val duration = try {
                        retriever.setDataSource(this, uri)
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                            ?.toLongOrNull() ?: 0L
                    } finally {
                        retriever.release()
                    }
                    if (duration > 0L) {
                        videoClips.add(
                            VideoClip(
                                System.nanoTime() + imported,
                                uri,
                                "Video ${videoClips.size + 1}",
                                duration
                            )
                        )
                        imported++
                    }
                } catch (_: Exception) {
                    setStatus("A video could not be imported")
                }
            }
            if (videoClips.isNotEmpty()) {
                videoUri = videoClips.first().uri
                playVideo(videoUri!!)
            }
            refreshTimeline()
            setStatus("$imported video clips imported")
        }

    private val audioPicker =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                musicUri = uri
                refreshTimeline()
                setStatus("Background music imported")
            }
        }

    private val imagePicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) { }
                imageOverlayUri = uri
                refreshTimeline()
                setStatus("Image / logo overlay selected")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        buildUI()
    }

        private fun buildUI() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }

        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(28))
        }

        fun textView(
            value: String,
            size: Float,
            color: Int,
            bold: Boolean = false
        ) = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(null, android.graphics.Typeface.BOLD)
        }

        fun card(title: String): LinearLayout {
            val wrapper = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(13), dp(12), dp(13), dp(13))
                setBackgroundColor(panel)
            }
            val params = LinearLayout.LayoutParams(-1, -2)
            params.bottomMargin = dp(12)

            wrapper.addView(textView(title, 15f, cyan, true))
            content.addView(wrapper, params)
            return wrapper
        }

        fun toolButton(
            parent: LinearLayout,
            title: String,
            action: () -> Unit
        ) {
            val button = Button(this).apply {
                text = title
                textSize = 10f
                isAllCaps = false
                setTextColor(white)
                setBackgroundColor(Color.rgb(42, 58, 86))
                setOnClickListener { action() }
            }
            val params = LinearLayout.LayoutParams(
                0,
                dp(46),
                1f
            )
            params.setMargins(dp(3), dp(4), dp(3), dp(4))
            parent.addView(button, params)
        }

        fun toolRow(
            parent: LinearLayout,
            first: Pair<String, () -> Unit>,
            second: Pair<String, () -> Unit>
        ) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            toolButton(row, first.first, first.second)
            toolButton(row, second.first, second.second)
            parent.addView(row)
        }

        // HEADER
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(16))
        }

        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        heading.addView(textView("AURIX", 25f, cyan, true))
        heading.addView(textView("VIDEO STUDIO  •  PRO EDITOR", 11f, white, true))
        header.addView(
            heading,
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        val newProject = smallButton("NEW PROJECT") {
            AlertDialog.Builder(this)
                .setTitle("Create new project?")
                .setMessage("Current timeline and imported media will be cleared.")
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("CREATE") { _, _ ->
                    scriptInput.setText("")
                    scenes.clear()
                    videoClips.clear()
                    videoUri = null
                    musicUri = null
                    voiceUri = null
                    imageOverlayUri = null
                    pipVideoUri = null
                    pipScale = 0.30f
                    pipPosition = "Bottom Right"
                    overlayText = ""
                    selectedFilter = "Original"
                    player?.stop()
                    player?.release()
                    player = null
                    playerView.player = null
                    refreshTimeline()
                    setStatus("New project created")
                }
                .show()
        }
        header.addView(newProject)
        content.addView(header)

        // PROJECT SETTINGS
        val projectCard = card("PROJECT SETTINGS")
        val projectName = edit("Project name")
        projectCard.addView(projectName)
        projectCard.addView(
            label("RAHASYA UNLIMITED  •  SHORTS WORKSPACE")
        )

        // PREVIEW
        val previewCard = card("PREVIEW MONITOR")

        playerView = PlayerView(this).apply {
            useController = true
            setBackgroundColor(Color.BLACK)
            resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
        }

        previewCard.addView(
            playerView,
            LinearLayout.LayoutParams(-1, dp(330))
        )

        val previewControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        toolButton(previewControls, "PLAY") {
            player?.play()
        }
        toolButton(previewControls, "PAUSE") {
            player?.pause()
        }
        toolButton(previewControls, "STOP") {
            player?.stop()
        }
        previewCard.addView(previewControls)

        previewCard.addView(
            label("Preview currently plays the selected source clip.")
        )

        // MEDIA IMPORT
        val mediaCard = card("MEDIA LIBRARY")

        toolRow(
            mediaCard,
            "IMPORT VIDEO" to {
                videoPicker.launch("video/*")
            },
            "IMPORT MUSIC" to {
                audioPicker.launch("audio/*")
            }
        )

        toolRow(
            mediaCard,
            "IMPORT PIP" to {
                pipVideoPicker.launch(arrayOf("video/*"))
            },
            "IMPORT IMAGE" to {
                imagePicker.launch(arrayOf("image/*"))
            }
        )

        // EDITING TOOLS
        val editCard = card("EDITING TOOLS")

        toolRow(
            editCard,
            "TRIM CLIPS" to {
                if (videoClips.isEmpty()) {
                    toast("Import a video first")
                } else {
                    showClipTrimDialog(0)
                }
            },
            "FILTERS" to {
                showFilterDialog()
            }
        )

        toolRow(
            editCard,
            "TEXT / SUBTITLE" to {
                showOverlayTextDialog()
            },
            "PIP POSITION" to {
                showPipPositionDialog()
            }
        )

        toolRow(
            editCard,
            "PIP SIZE" to {
                showPipSizeDialog()
            },
            "REMOVE OVERLAYS" to {
                imageOverlayUri = null
                overlayText = ""
                refreshTimeline()
                setStatus("Overlays removed")
            }
        )

        toolRow(
            editCard,
            "REMOVE PIP" to {
                pipVideoUri = null
                refreshTimeline()
                setStatus("PIP removed")
            },
            "ADD SCENE" to {
                addScene()
            }
        )

        // SCRIPT AND VOICE
        val scriptCard = card("SCRIPT & VOICE STUDIO")

        scriptInput = EditText(this).apply {
            hint = "Paste your Hindi narration script here..."
            setTextColor(white)
            setHintTextColor(Color.GRAY)
            textSize = 15f
            minLines = 5
            gravity = Gravity.TOP
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(Color.rgb(12, 18, 34))
        }

        scriptCard.addView(
            scriptInput,
            LinearLayout.LayoutParams(-1, -2)
        )

        toolRow(
            scriptCard,
            "GENERATE SCENES" to {
                generateScenes()
            },
            "PLAY NARRATION" to {
                val value = scriptInput.text.toString().trim()
                if (value.isNotEmpty()) {
                    tts.speak(
                        value,
                        TextToSpeech.QUEUE_FLUSH,
                        null,
                        "aurix_script"
                    )
                } else {
                    toast("Enter script first")
                }
            }
        )

        toolRow(
            scriptCard,
            "STOP VOICE" to {
                tts.stop()
            },
            "CREATE VOICE AUDIO" to {
                generateNarrationAudio()
            }
        )

        // TIMELINE
        val timelineCard = card("MULTI-TRACK TIMELINE")

        timeline = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setBackgroundColor(Color.rgb(12, 18, 34))
        }

        timelineCard.addView(timeline)

        timelineCard.addView(
            label("Manage imported clips, scenes, trims and track order below.")
        )

        // AUDIO MIXER
        val mixerCard = card("AUDIO MIXER")

        addVolumeControl(mixerCard, "VIDEO VOLUME", 100) {
            videoVolume = it
            player?.volume = it
        }

        addVolumeControl(mixerCard, "VOICE VOLUME", 100) {
            voiceVolume = it
        }

        addVolumeControl(mixerCard, "MUSIC VOLUME", 25) {
            musicVolume = it
        }

        // VOICE PROCESSING
        val voiceCard = card("VOICE ENHANCEMENT")

        voiceCard.addView(
            label("Three-band EQ and compressor for narration export.")
        )

        addVoiceEqControl(
            voiceCard,
            "BASS",
            voiceBassDb
        ) {
            voiceBassDb = it
        }

        addVoiceEqControl(
            voiceCard,
            "MID",
            voiceMidDb
        ) {
            voiceMidDb = it
        }

        addVoiceEqControl(
            voiceCard,
            "TREBLE",
            voiceTrebleDb
        ) {
            voiceTrebleDb = it
        }

        addVoiceCompressorControl(voiceCard)

        toolButton(
            voiceCard,
            if (voiceEnhancementEnabled) {
                "VOICE PROCESSING: ON"
            } else {
                "VOICE PROCESSING: OFF"
            }
        ) {
            voiceEnhancementEnabled = !voiceEnhancementEnabled
            setStatus(
                if (voiceEnhancementEnabled) {
                    "Voice processing enabled"
                } else {
                    "Voice processing bypassed"
                }
            )
            toast(
                if (voiceEnhancementEnabled) "Voice EQ enabled"
                else "Voice EQ bypassed"
            )
        }

        // EXPORT
        val exportCard = card("FINAL VIDEO EXPORT")

        exportCard.addView(
            textView(
                "FULL HD  •  1080 × 1920  •  VERTICAL 9:16",
                13f,
                white,
                true
            )
        )

        exportCard.addView(
            label("Export location: Movies/AURIX")
        )

        exportProgress = ProgressBar(
            this,
            null,
            android.R.attr.progressBarStyleHorizontal
        ).apply {
            max = 100
            progress = 0
        }

        exportCard.addView(
            exportProgress,
            LinearLayout.LayoutParams(-1, dp(12))
        )

        exportProgressText = textView(
            "Export: 0%",
            13f,
            cyan,
            true
        )

        exportCard.addView(exportProgressText)

        val exportButton = actionButton("CREATE COMPLETE VIDEO") {
            exportFinal()
        }
        exportCard.addView(exportButton)

        exportCard.addView(
            actionButton("CANCEL EXPORT") {
                cancelExport()
            }
        )

        // STATUS
        status = textView(
            "AURIX CORE ONLINE  •  READY",
            13f,
            cyan,
            true
        ).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(16), dp(8), dp(16))
        }

        content.addView(status)

        scroll.addView(content)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(-1, -1)
        )

        setContentView(root)
        refreshTimeline()
    }

    private fun addVolumeControl(
        content: LinearLayout,
        title: String,
        initial: Int,
        onChanged: (Float) -> Unit
    ) {
        val valueLabel = label("$title: $initial%")
        content.addView(valueLabel)
        content.addView(SeekBar(this).apply {
            max = 100
            progress = initial
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    valueLabel.text = "$title: $progress%"
                    onChanged(progress / 100f)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        })
    }
    private fun addVoiceEqControl(
        content: LinearLayout,
        title: String,
        initialDb: Float,
        onChanged: (Float) -> Unit
    ) {
        val initialProgress = ((initialDb.coerceIn(-12f, 12f) + 12f) * 10f).toInt()
        val valueLabel = label("$title: ${"%.1f".format(Locale.US, initialDb)} dB")
        content.addView(valueLabel)
        content.addView(SeekBar(this).apply {
            max = 240
            progress = initialProgress
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    seekBar: SeekBar?,
                    progress: Int,
                    fromUser: Boolean
                ) {
                    val db = (progress - 120) / 10f
                    valueLabel.text = "$title: ${"%.1f".format(Locale.US, db)} dB"
                    onChanged(db)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        })
    }

    private fun addVoiceCompressorControl(content: LinearLayout) {
        val initial = (voiceCompressorAmount.coerceIn(0f, 1f) * 100f).toInt()
        val valueLabel = label("COMPRESSOR: $initial%")
        content.addView(valueLabel)
        content.addView(SeekBar(this).apply {
            max = 100
            progress = initial
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    seekBar: SeekBar?,
                    progress: Int,
                    fromUser: Boolean
                ) {
                    voiceCompressorAmount = progress / 100f
                    valueLabel.text = "COMPRESSOR: $progress%"
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        })
    }

    private fun showPipPositionDialog() {
    val positions = arrayOf(
        "Top Left", "Top Right",
        "Bottom Left", "Bottom Right", "Center"
    )

    AlertDialog.Builder(this)
        .setTitle("PIP Position")
        .setSingleChoiceItems(
            positions,
            positions.indexOf(pipPosition).coerceAtLeast(0)
        ) { dialog, which ->
            pipPosition = positions[which]
            dialog.dismiss()
            refreshTimeline()
            setStatus("PIP position updated")
        }
        .setNegativeButton("CANCEL", null)
        .show()
}

private fun showPipSizeDialog() {
    val names = arrayOf(
        "Small • 20%",
        "Medium • 30%",
        "Large • 40%",
        "Extra Large • 50%"
    )
    val values = floatArrayOf(0.20f, 0.30f, 0.40f, 0.50f)

    val selected = values.indices.minByOrNull {
        kotlin.math.abs(values[it] - pipScale)
    } ?: 1

    AlertDialog.Builder(this)
        .setTitle("PIP Size")
        .setSingleChoiceItems(names, selected) { dialog, which ->
            pipScale = values[which]
            dialog.dismiss()
            refreshTimeline()
            setStatus("PIP size updated")
        }
        .setNegativeButton("CANCEL", null)
        .show()
}

    private fun generateScript(topic: String) {
        if (topic.isBlank()) {
            toast("Enter a topic first")
            return
        }
        if (BuildConfig.GEMINI_API_KEY.isBlank()) {
            toast("Gemini API key not configured")
            return
        }
        setStatus("Gemini API connection is not implemented in this screen.")
        toast("Gemini API connection needs to be configured")
    }

    private fun generateScenes() {
        val script = scriptInput.text.toString().trim()
        if (script.isEmpty()) {
            toast("Enter script first")
            return
        }
        scenes.clear()
        val sentences = script.split(Regex("(?<=[.!?।])\\s+")).filter { it.isNotBlank() }
        val chunks = sentences.chunked(maxOf(1, (sentences.size + 5) / 6))
        chunks.forEachIndexed { index, lines ->
            scenes.add(Scene("Scene ${index + 1}", lines.joinToString(" ")))
        }
        refreshTimeline()
        setStatus("${scenes.size} scenes created")
    }

    private fun addScene() {
        scenes.add(Scene("Scene ${scenes.size + 1}", "Enter narration for this scene"))
        refreshTimeline()
    }

    private fun refreshTimeline() {
        if (!::timeline.isInitialized) return
        timeline.removeAllViews()
        timeline.addView(label("VIDEO TRACK • ${videoClips.size} CLIPS"))
        if (videoClips.isEmpty()) timeline.addView(trackBlock("No video clips imported"))

        videoClips.forEachIndexed { index, clip ->
            val item = trackItem("${index + 1}. ${clip.title}",
                "Duration: ${clip.durationMs / 1000}s • Trim: ${clip.trimStartMs / 1000}s - ${clip.trimEndMs / 1000}s")
            val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            controls.addView(smallButton("TRIM") { showClipTrimDialog(index) })
            controls.addView(smallButton("UP") { moveVideoClip(index, -1) })
            controls.addView(smallButton("DOWN") { moveVideoClip(index, 1) })
            controls.addView(smallButton("DELETE") {
                videoClips.removeAt(index)
                videoUri = videoClips.firstOrNull()?.uri
                if (videoUri != null) playVideo(videoUri!!) else player?.stop()
                refreshTimeline()
            })
            item.addView(controls)
            timeline.addView(item)
        }

        timeline.addView(label("OVERLAY TRACK"))
        timeline.addView(label("PIP VIDEO TRACK"))
timeline.addView(
    trackBlock(
        if (pipVideoUri == null) {
            "No PIP video selected"
        } else {
            "PIP video imported • $pipPosition • ${(pipScale * 100).toInt()}%"
        }
    )
)
        timeline.addView(trackBlock(
            (if (imageOverlayUri != null) "Image/logo added" else "No image overlay") +
                if (overlayText.isNotBlank()) " • Text: $overlayText" else ""
        ))
        timeline.addView(label("FILTER • $selectedFilter"))
        timeline.addView(label("MUSIC TRACK"))
        timeline.addView(trackBlock(if (musicUri == null) "No music selected" else "Background music imported"))
        timeline.addView(label("VOICE TRACK"))
        timeline.addView(trackBlock(if (voiceUri == null) "No generated voice audio" else "Narration audio ready"))
        timeline.addView(label("SCENE TRACK"))

        scenes.forEachIndexed { index, scene ->
            val item = trackItem("${index + 1}. ${scene.title}", scene.narration)
            val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            controls.addView(smallButton("EDIT") { editScene(index) })
            controls.addView(smallButton("DUPLICATE") { duplicateScene(index) })
            controls.addView(smallButton("SPLIT") { splitScene(index) })
            controls.addView(smallButton("UP") { moveScene(index, -1) })
            controls.addView(smallButton("DOWN") { moveScene(index, 1) })
            controls.addView(smallButton("DELETE") {
                scenes.removeAt(index)
                refreshTimeline()
            })
            item.addView(controls)
            timeline.addView(item)
        }
    }

    private fun trackItem(title: String, description: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(10, 10, 10, 10)
            setBackgroundColor(Color.rgb(34, 46, 72))
            addView(TextView(this@YouTubeStudioActivity).apply {
                text = title
                textSize = 15f
                setTextColor(cyan)
            })
            addView(TextView(this@YouTubeStudioActivity).apply {
                text = description
                textSize = 12f
                setTextColor(white)
                maxLines = 4
            })
        }
    }

    private fun moveVideoClip(index: Int, direction: Int) {
        val next = index + direction
        if (next !in videoClips.indices) return
        val clip = videoClips.removeAt(index)
        videoClips.add(next, clip)
        refreshTimeline()
    }

    private fun showClipTrimDialog(index: Int) {
        if (index !in videoClips.indices) return
        val clip = videoClips[index]
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 12, 24, 12)
        }
        val start = EditText(this).apply {
            hint = "Start seconds"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText((clip.trimStartMs / 1000.0).toString())
        }
        val end = EditText(this).apply {
            hint = "End seconds"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText((clip.trimEndMs / 1000.0).toString())
        }
        layout.addView(start)
        layout.addView(end)
        AlertDialog.Builder(this)
            .setTitle("Trim ${clip.title}")
            .setView(layout)
            .setPositiveButton("APPLY") { _, _ ->
                val a = start.text.toString().toDoubleOrNull() ?: -1.0
                val b = end.text.toString().toDoubleOrNull() ?: -1.0
                val startMs = (a * 1000).toLong()
                val endMs = (b * 1000).toLong()
                if (startMs < 0 || endMs <= startMs || endMs > clip.durationMs) {
                    toast("Invalid trim range")
                } else {
                    clip.trimStartMs = startMs
                    clip.trimEndMs = endMs
                    refreshTimeline()
                }
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun duplicateScene(index: Int) {
        if (index !in scenes.indices) return
        val s = scenes[index]
        scenes.add(index + 1, Scene("${s.title} Copy", s.narration, s.visual, s.clip, s.trimStartMs, s.trimEndMs))
        refreshTimeline()
    }

    private fun splitScene(index: Int) {
        if (index !in scenes.indices) return
        val s = scenes[index]
        val words = s.narration.trim().split(Regex("\\s+"))
        if (words.size < 2) {
            toast("Scene narration is too short to split")
            return
        }
        val middle = words.size / 2
        s.narration = words.take(middle).joinToString(" ")
        scenes.add(index + 1, Scene("${s.title} Part 2", words.drop(middle).joinToString(" "), s.visual, s.clip))
        refreshTimeline()
    }

    private fun editScene(index: Int) {
        if (index !in scenes.indices) return
        val input = EditText(this).apply {
            setText(scenes[index].narration)
            setTextColor(Color.BLACK)
            minLines = 4
        }
        AlertDialog.Builder(this)
            .setTitle("Edit ${scenes[index].title}")
            .setView(input)
            .setPositiveButton("SAVE") { _, _ ->
                scenes[index].narration = input.text.toString()
                refreshTimeline()
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun moveScene(index: Int, direction: Int) {
        val next = index + direction
        if (next !in scenes.indices) return
        val scene = scenes.removeAt(index)
        scenes.add(next, scene)
        refreshTimeline()
    }

    private fun showOverlayTextDialog() {
        val input = EditText(this).apply {
            hint = "Title / subtitle / watermark"
            setText(overlayText)
            setTextColor(Color.BLACK)
            minLines = 2
        }
        AlertDialog.Builder(this)
            .setTitle("Text overlay")
            .setView(input)
            .setPositiveButton("APPLY") { _, _ ->
                overlayText = input.text.toString().trim()
                refreshTimeline()
                setStatus("Text overlay updated")
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun showFilterDialog() {
        val filters = arrayOf("Original", "Black & White", "Negative", "Bright", "Dark", "High Contrast")
        AlertDialog.Builder(this)
            .setTitle("Select export filter")
            .setSingleChoiceItems(filters, filters.indexOf(selectedFilter).coerceAtLeast(0)) { dialog, which ->
                selectedFilter = filters[which]
                dialog.dismiss()
                refreshTimeline()
                setStatus("$selectedFilter filter selected for export")
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun buildGainProcessors(gain: Float): List<androidx.media3.common.audio.AudioProcessor> {
        val processor = ChannelMixingAudioProcessor()
        val safeGain = gain.coerceIn(0f, 1f)
        for (channels in 1..8) {
            val coefficients = FloatArray(channels * channels)
            for (i in 0 until channels) coefficients[i * channels + i] = safeGain
            processor.putChannelMixingMatrix(
                ChannelMixingMatrix(channels, channels, coefficients)
            )
        }
        return listOf(processor)
    }

    private fun buildVideoEffects(): List<Effect> {
        val effects = mutableListOf<Effect>()
        // Vertical Full HD 1080p output
effects.add(
    Presentation.createForWidthAndHeight(
        1080,
        1920,
        Presentation.LAYOUT_SCALE_TO_FIT
    )
)
        when (selectedFilter) {
            "Black & White" -> effects.add(RgbFilter.createGrayscaleFilter())
            "Negative" -> effects.add(RgbFilter.createInvertedFilter())
            "Bright" -> effects.add(Brightness(0.18f))
            "Dark" -> effects.add(Brightness(-0.18f))
            "High Contrast" -> effects.add(Contrast(0.35f))
        }

        val overlays = mutableListOf<androidx.media3.effect.TextureOverlay>()
        imageOverlayUri?.let { uri ->
            val settings = StaticOverlaySettings.Builder()
                .setAlphaScale(0.92f)
                .setBackgroundFrameAnchor(0.78f, -0.78f)
                .setScale(0.22f, 0.22f)
                .build()
            overlays.add(BitmapOverlay.createStaticBitmapOverlay(this, uri, settings))
        }
        if (overlayText.isNotBlank()) {
            val text = SpannableString(overlayText)
            text.setSpan(ForegroundColorSpan(Color.WHITE), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            val settings = StaticOverlaySettings.Builder()
                .setAlphaScale(1f)
                .setBackgroundFrameAnchor(0f, -0.78f)
                .setScale(0.55f, 0.55f)
                .build()
            overlays.add(TextOverlay.createStaticTextOverlay(text, settings))
        }
       if (overlays.isNotEmpty()) {
    effects.add(OverlayEffect(ImmutableList.copyOf(overlays)))
}
return effects
    }

    private fun playVideo(uri: Uri) {
        player?.release()
        player = ExoPlayer.Builder(this).build().also {
            playerView.player = it
            it.setMediaItem(MediaItem.fromUri(uri))
            it.prepare()
            it.playWhenReady = false
            it.volume = videoVolume
        }
    }

    private fun generateNarrationAudio() {
        val text = scriptInput.text.toString().trim()
        if (text.isEmpty()) {
            toast("Enter narration first")
            return
        }
        val folder = File(getExternalFilesDir(Environment.DIRECTORY_MUSIC), "AURIX")
        if (!folder.exists()) folder.mkdirs()
        val output = File(folder, "aurix_narration.wav")

        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                runOnUiThread {
                    if (output.exists() && output.length() > 0) {
                        voiceUri = Uri.fromFile(output)
                        refreshTimeline()
                        setStatus("Hindi narration ready for export")
                        toast("Voice audio ready")
                    } else setStatus("Narration file was not created")
                }
            }
            override fun onError(utteranceId: String?) {
                runOnUiThread { setStatus("Narration generation failed") }
            }
        })
        val result = tts.synthesizeToFile(text, null, output, "aurix_narration")
        if (result == TextToSpeech.SUCCESS) setStatus("Generating Hindi narration...")
        else toast("TTS generation could not start")
    }
    private fun buildPipCompositorSettings(): VideoCompositorSettings =
    object : VideoCompositorSettings {

        override fun getOutputSize(inputSizes: List<Size>): Size {
            // PIP sequence 0, main video sequence 1
            return inputSizes.getOrElse(1) { inputSizes.first() }
        }

        override fun getOverlaySettings(
            inputId: Int,
            presentationTimeUs: Long
        ): OverlaySettings {

            if (inputId != 0) {
                return StaticOverlaySettings.Builder().build()
            }

            val anchor = when (pipPosition) {
                "Top Left" -> -0.72f to 0.72f
                "Top Right" -> 0.72f to 0.72f
                "Bottom Left" -> -0.72f to -0.72f
                "Center" -> 0f to 0f
                else -> 0.72f to -0.72f
            }

            return StaticOverlaySettings.Builder()
                .setScale(pipScale, pipScale)
                .setOverlayFrameAnchor(0f, 0f)
                .setBackgroundFrameAnchor(anchor.first, anchor.second)
                .build()
        }
    }

    private fun exportFinal() {
        if (videoClips.isEmpty()) {
            toast("Import video clips first")
            return
        }
        if (exporting) {
            toast("Export already running")
            return
        }
        val folder = File(getExternalFilesDir(Environment.DIRECTORY_MOVIES), "AURIX")
        if (!folder.exists()) folder.mkdirs()
        val output = File(folder, "AURIX_${System.currentTimeMillis()}.mp4")

        try {
            val videoItems = videoClips.map { clip ->
                val clipping = MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(clip.trimStartMs)
                    .setEndPositionMs(clip.trimEndMs)
                    .build()
                val media = MediaItem.Builder()
                    .setUri(clip.uri)
                    .setClippingConfiguration(clipping)
                    .build()
                EditedMediaItem.Builder(media)
                    .setEffects(Effects(buildGainProcessors(videoVolume), buildVideoEffects()))
                    .build()
            }
            val sequences = ArrayList<EditedMediaItemSequence>()

pipVideoUri?.let { uri ->
    val pipItem = EditedMediaItem.Builder(MediaItem.fromUri(uri))
        .setRemoveAudio(true)
        .build()

    sequences.add(EditedMediaItemSequence(listOf(pipItem)))
}

sequences.add(EditedMediaItemSequence(videoItems))


            voiceUri?.let { uri ->
                val voiceItem = EditedMediaItem.Builder(MediaItem.fromUri(uri))
                    .setRemoveVideo(true)
                    .setEffects(
                        Effects(
                            buildGainProcessors(voiceVolume) +
                                if (voiceEnhancementEnabled) {
                                    listOf(
                                        VoiceEnhancementAudioProcessor(
                                            bassDb = voiceBassDb,
                                            midDb = voiceMidDb,
                                            trebleDb = voiceTrebleDb,
                                            compressorAmount = voiceCompressorAmount
                                        )
                                    )
                                } else {
                                    emptyList()
                                },
                            emptyList()
                        )
                    )
                    .build()
                sequences.add(EditedMediaItemSequence(listOf(voiceItem), false))
            }

            musicUri?.let { uri ->
                val musicItem = EditedMediaItem.Builder(MediaItem.fromUri(uri))
                    .setRemoveVideo(true)
                    .setEffects(Effects(buildGainProcessors(musicVolume), emptyList()))
                    .build()
                sequences.add(EditedMediaItemSequence(listOf(musicItem), true))
            }

            val compositionBuilder = Composition.Builder(sequences)

if (pipVideoUri != null) {
    compositionBuilder.setVideoCompositorSettings(
        buildPipCompositorSettings()
    )
}

val composition = compositionBuilder.build()
            transformer = Transformer.Builder(this)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        exporting = false
                        exportHandler.removeCallbacks(progressRunnable)
                        exportProgress.progress = 100
                        exportProgressText.text = "Export completed: 100%"
                        setStatus("Video saved: ${output.absolutePath}")
                        toast("AURIX video exported successfully")
                        transformer = null
                        exportFile = null
                    }
                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        exporting = false
                        exportHandler.removeCallbacks(progressRunnable)
                        setStatus("Export failed: ${exportException.message}")
                        toast("Export failed")
                        output.delete()
                        transformer = null
                        exportFile = null
                    }
                })
                .build()

            exportFile = output
            exporting = true
            exportProgress.progress = 0
            exportProgressText.text = "Preparing export..."
            setStatus("Rendering clips, overlays, filters and audio...")
            transformer?.start(composition, output.absolutePath)
            exportHandler.post(progressRunnable)
        } catch (e: Exception) {
            exporting = false
            exportHandler.removeCallbacks(progressRunnable)
            output.delete()
            transformer = null
            exportFile = null
            setStatus("Export error: ${e.message}")
            toast("Could not start export")
        }
    }

    private fun cancelExport() {
        if (!exporting) {
            toast("No export running")
            return
        }
        try {
            transformer?.cancel()
        } catch (e: Exception) {
            setStatus("Cancel error: ${e.message}")
        }
        exportHandler.removeCallbacks(progressRunnable)
        exporting = false
        transformer = null
        exportFile?.let { if (it.exists()) it.delete() }
        exportFile = null
        exportProgress.progress = 0
        exportProgressText.text = "Export cancelled"
        setStatus("Export cancelled")
        toast("Export cancelled")
    }

    private fun label(value: String): TextView = TextView(this).apply {
        text = value
        textSize = 12f
        setTextColor(Color.LTGRAY)
        setPadding(4, 8, 4, 8)
    }

    private fun trackBlock(value: String): TextView = TextView(this).apply {
        text = value
        textSize = 14f
        setTextColor(white)
        setPadding(12, 14, 12, 14)
        setBackgroundColor(Color.rgb(35, 48, 75))
    }

    private fun edit(hintText: String): EditText = EditText(this).apply {
        hint = hintText
        setTextColor(white)
        setHintTextColor(Color.GRAY)
        textSize = 15f
        setPadding(12, 10, 12, 10)
        setBackgroundColor(panel)
    }

    private fun actionButton(title: String, action: () -> Unit): Button =
        Button(this).apply {
            text = title
            setTextColor(Color.BLACK)
            textSize = 12f
            setBackgroundColor(cyan)
            isAllCaps = false
            setOnClickListener { action() }
            val params = LinearLayout.LayoutParams(-1, dp(48))
            params.setMargins(0, dp(5), 0, dp(5))
            layoutParams = params
        }

    private fun smallButton(title: String, action: () -> Unit): Button =
        Button(this).apply {
            text = title
            textSize = 10f
            isAllCaps = false
            setOnClickListener { action() }
        }

    private fun setStatus(message: String) {
        runOnUiThread {
            if (::status.isInitialized) status.text = message
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun sectionTitle(value: String): TextView = TextView(this).apply {
        text = value
        textSize = 17f
        setTextColor(cyan)
        setPadding(4, 20, 4, 10)
    }

    override fun onInit(result: Int) {
        if (result == TextToSpeech.SUCCESS) {
            val languageResult = tts.setLanguage(Locale("hi", "IN"))
            if (languageResult == TextToSpeech.LANG_MISSING_DATA ||
                languageResult == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                tts.language = Locale.US
            }
        }
    }

    override fun onDestroy() {
        playerView.player = null
        player?.release()
        player = null
        if (exporting) transformer?.cancel()
        exportHandler.removeCallbacks(progressRunnable)
        transformer = null
        tts.stop()
        tts.shutdown()
        super.onDestroy()
    }
}

/**
 * Narration-only three-band EQ and gentle compressor.
 *
 * Supports PCM 16-bit and PCM float input. Other encodings are left untouched
 * by returning AudioFormat.NOT_SET from onConfigure.
 */
@UnstableApi
private class VoiceEnhancementAudioProcessor(
    private val bassDb: Float,
    private val midDb: Float,
    private val trebleDb: Float,
    private val compressorAmount: Float
) : BaseAudioProcessor() {

    private var channelCount = 0
    private var sampleRate = 0
    private var lowState = FloatArray(0)
    private var midLowState = FloatArray(0)

    private val bassGain = dbToGain(bassDb.coerceIn(-12f, 12f))
    private val midGain = dbToGain(midDb.coerceIn(-12f, 12f))
    private val trebleGain = dbToGain(trebleDb.coerceIn(-12f, 12f))
    private val compression = compressorAmount.coerceIn(0f, 1f)

    override fun onConfigure(
        inputAudioFormat: AudioProcessor.AudioFormat
    ): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            return AudioProcessor.AudioFormat.NOT_SET
        }

        channelCount = inputAudioFormat.channelCount
        sampleRate = inputAudioFormat.sampleRate
        lowState = FloatArray(channelCount)
        midLowState = FloatArray(channelCount)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val inputBytes = inputBuffer.remaining()
        if (inputBytes <= 0 || channelCount <= 0 || sampleRate <= 0) return

        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (isFloat) 4 else 2
        val sampleCount = inputBytes / bytesPerSample
        val outputBuffer = replaceOutputBuffer(sampleCount * bytesPerSample)
        outputBuffer.order(ByteOrder.nativeOrder())

        if (isFloat) {
            val input = inputBuffer.slice().order(ByteOrder.nativeOrder()).asFloatBuffer()
            val output = outputBuffer.asFloatBuffer()
            for (i in 0 until sampleCount) {
                val channel = i % channelCount
                val processed = processSample(input.get(), channel)
                output.put(processed)
            }
            outputBuffer.position(sampleCount * bytesPerSample)
        } else {
            val input = inputBuffer.slice().order(ByteOrder.nativeOrder()).asShortBuffer()
            val output = outputBuffer.asShortBuffer()
            for (i in 0 until sampleCount) {
                val channel = i % channelCount
                val sample = input.get() / 32768f
                val processed = processSample(sample, channel)
                val pcm = (processed * 32767f).toInt().coerceIn(-32768, 32767)
                output.put(pcm.toShort())
            }
            outputBuffer.position(sampleCount * bytesPerSample)
        }

        inputBuffer.position(inputBuffer.limit())
        outputBuffer.flip()
    }

    private fun processSample(input: Float, channel: Int): Float {
        val x = input.coerceIn(-1f, 1f)

        // One-pole low-pass splits the signal into low, mid and high bands.
        val lowAlpha = (1f - kotlin.math.exp(
            (-2.0 * Math.PI * 180.0 / sampleRate).toFloat()
        )).coerceIn(0f, 1f)
        val midAlpha = (1f - kotlin.math.exp(
            (-2.0 * Math.PI * 3500.0 / sampleRate).toFloat()
        )).coerceIn(0f, 1f)

        lowState[channel] += lowAlpha * (x - lowState[channel])
        midLowState[channel] += midAlpha * (x - midLowState[channel])

        val low = lowState[channel]
        val mid = midLowState[channel] - low
        val high = x - midLowState[channel]

        var y = low * bassGain + mid * midGain + high * trebleGain

        // Gentle fixed-knee style peak compression. Amount 0 bypasses compression.
        if (compression > 0f) {
            val threshold = 0.72f
            val magnitude = kotlin.math.abs(y)
            if (magnitude > threshold) {
                val excess = magnitude - threshold
                val ratio = 1f + (compression * 3f)
                val compressed = threshold + excess / ratio
                y = kotlin.math.sign(y) * compressed
            }
        }

        // Soft saturation prevents hard digital clipping after EQ boosts.
        return kotlin.math.tanh(y * 1.15f) / kotlin.math.tanh(1.15f)
    }
    
        override fun onFlush() {
        lowState.fill(0f)
        midLowState.fill(0f)
    }

    override fun onReset() {
        channelCount = 0
        sampleRate = 0
        lowState = FloatArray(0)
        midLowState = FloatArray(0)
    }

    private fun dbToGain(db: Float): Float {
        return Math.pow(10.0, (db / 20f).toDouble()).toFloat()
    }
}

