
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
import android.view.Gravity
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File
import java.util.Locale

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

    private var exporting = false
    private var exportFile: File? = null

    private var videoVolume = 1f
    private var voiceVolume = 1f
    private var musicVolume = 0.25f

    private data class VideoClip(
        val id: Long,
        var uri: Uri,
        var title: String,
        var durationMs: Long,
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
            val currentTransformer = transformer ?: return

            try {
                val state = currentTransformer.getProgress(progressHolder)

                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    val progress = progressHolder.progress
                    exportProgress.progress = progress
                    exportProgressText.text = "Exporting: $progress%"
                }

                if (exporting &&
                    state != Transformer.PROGRESS_STATE_NOT_STARTED
                ) {
                    exportHandler.postDelayed(this, 500)
                }
            } catch (e: Exception) {
                setStatus("Progress error: ${e.message}")
            }
        }
    }

    // MULTIPLE VIDEO PICKER
    private val videoPicker =
        registerForActivityResult(
            ActivityResultContracts.GetMultipleContents()
        ) { uris: List<Uri> ->

            if (uris.isNotEmpty()) {
                var imported = 0

                uris.forEach { uri ->
                    try {
                        val retriever = MediaMetadataRetriever()
                        retriever.setDataSource(this, uri)

                        val duration = retriever
                            .extractMetadata(
                                MediaMetadataRetriever.METADATA_KEY_DURATION
                            )?.toLongOrNull() ?: 0L

                        retriever.release()

                        if (duration > 0L) {
                            val clipNumber = videoClips.size + 1

                            videoClips.add(
                                VideoClip(
                                    id = System.nanoTime() + imported,
                                    uri = uri,
                                    title = "Video $clipNumber",
                                    durationMs = duration
                                )
                            )

                            imported++
                        }
                    } catch (e: Exception) {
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
        }

    // BACKGROUND MUSIC PICKER
    private val audioPicker =
        registerForActivityResult(
            ActivityResultContracts.GetContent()
        ) { uri: Uri? ->
            if (uri != null) {
                musicUri = uri
                refreshTimeline()
                setStatus("Background audio imported")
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
            setPadding(16, 18, 16, 20)
            setBackgroundColor(bg)
        }

        val scroll = ScrollView(this)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        content.addView(
            TextView(this).apply {
                text = "AURIX VIDEO STUDIO"
                textSize = 23f
                setTextColor(cyan)
                gravity = Gravity.CENTER
                setPadding(8, 12, 8, 6)
            }
        )

        content.addView(label("RAHASYA UNLIMITED • SHORTS WORKSPACE"))

        content.addView(sectionTitle("PROJECT"))

        val projectName = edit("Project name")
        content.addView(projectName)

        val topic = edit("Enter video topic")
        content.addView(topic)

        content.addView(actionButton("NEW PROJECT") {
            scriptInput.setText("")
            scenes.clear()
            videoClips.clear()

            videoUri = null
            musicUri = null
            voiceUri = null

            player?.stop()

            refreshTimeline()
            setStatus("New project created")
        })

        content.addView(actionButton("GENERATE SCRIPT WITH AI") {
            generateScript(topic.text.toString())
        })

        content.addView(sectionTitle("SCRIPT & NARRATION"))

        scriptInput = EditText(this).apply {
            hint = "Paste your Hindi script here..."
            setTextColor(white)
            setHintTextColor(Color.GRAY)
            textSize = 16f
            minLines = 6
            gravity = Gravity.TOP
            setPadding(14, 14, 14, 14)
            setBackgroundColor(panel)
        }

        content.addView(scriptInput)

        content.addView(actionButton("GENERATE SCENES") {
            generateScenes()
        })

        content.addView(actionButton("PLAY NARRATION") {
            val text = scriptInput.text.toString().trim()

            if (text.isNotEmpty()) {
                tts.speak(
                    text,
                    TextToSpeech.QUEUE_FLUSH,
                    null,
                    "aurix_script"
                )
            } else {
                toast("Enter script first")
            }
        })

        content.addView(actionButton("STOP NARRATION") {
            tts.stop()
        })

        content.addView(actionButton("GENERATE NARRATION AUDIO") {
            generateNarrationAudio()
        })

        content.addView(sectionTitle("VIDEO PREVIEW"))

        playerView = PlayerView(this).apply {
            useController = true
            setBackgroundColor(Color.BLACK)
        }

        content.addView(
            playerView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(220)
            )
        )

        content.addView(actionButton("IMPORT MULTIPLE VIDEOS") {
            videoPicker.launch("video/*")
        })

        content.addView(actionButton("IMPORT BACKGROUND MUSIC") {
            audioPicker.launch("audio/*")
        })

        content.addView(actionButton("PLAY VIDEO") {
            player?.play()
        })

        content.addView(actionButton("PAUSE VIDEO") {
            player?.pause()
        })

        content.addView(actionButton("STOP VIDEO") {
            player?.stop()
        })

        content.addView(sectionTitle("AUDIO MIXER"))

        addVolumeControl(content, "VIDEO VOLUME", 100) {
            videoVolume = it
            player?.volume = it
        }

        addVolumeControl(content, "VOICE VOLUME", 100) {
            voiceVolume = it
        }

        addVolumeControl(content, "MUSIC VOLUME", 25) {
            musicVolume = it
        }

        content.addView(sectionTitle("MULTI-CLIP TIMELINE"))

        timeline = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(10, 10, 10, 10)
            setBackgroundColor(panel)
        }

        content.addView(timeline)

        content.addView(actionButton("ADD SCENE") {
            addScene()
        })

        content.addView(actionButton("SPLIT SCENES FROM SCRIPT") {
            generateScenes()
        })

        content.addView(sectionTitle("EXPORT"))

        content.addView(actionButton("CREATE COMPLETE VIDEO") {
            exportFinal()
        })

        exportProgress = ProgressBar(
            this,
            null,
            android.R.attr.progressBarStyleHorizontal
        ).apply {
            max = 100
            progress = 0
        }

        content.addView(
            exportProgress,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(18)
            )
        )

        exportProgressText = TextView(this).apply {
            text = "Export: 0%"
            setTextColor(cyan)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(8, 8, 8, 8)
        }

        content.addView(exportProgressText)

        content.addView(actionButton("CANCEL EXPORT") {
            cancelExport()
        })

        status = TextView(this).apply {
            text = "AURIX Core Online"
            textSize = 14f
            setTextColor(cyan)
            setPadding(8, 20, 8, 12)
            gravity = Gravity.CENTER
        }

        content.addView(status)

        scroll.addView(content)
        root.addView(scroll)
        setContentView(root)

        refreshTimeline()
    }

    private fun addVolumeControl(
        content: LinearLayout,
        title: String,
        initial: Int,
        onVolumeChanged: (Float) -> Unit
    ) {
        val volumeLabel = label("$title: $initial%")
        content.addView(volumeLabel)

        val slider = SeekBar(this).apply {
            max = 100
            progress = initial

            setOnSeekBarChangeListener(
                object : SeekBar.OnSeekBarChangeListener {

                    override fun onProgressChanged(
                        seekBar: SeekBar?,
                        progress: Int,
                        fromUser: Boolean
                    ) {
                        volumeLabel.text = "$title: $progress%"
                        onVolumeChanged(progress / 100f)
                    }

                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {}
                }
            )
        }

        content.addView(slider)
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

        val sentences = script
            .split(Regex("(?<=[.!?।])\\s+"))
            .filter { it.isNotBlank() }

        val chunks = sentences.chunked(
            maxOf(1, (sentences.size + 5) / 6)
        )

        chunks.forEachIndexed { index, lines ->
            scenes.add(
                Scene(
                    title = "Scene ${index + 1}",
                    narration = lines.joinToString(" ")
                )
            )
        }

        refreshTimeline()
        setStatus("${scenes.size} scenes created")
    }

    private fun addScene() {
        scenes.add(
            Scene(
                title = "Scene ${scenes.size + 1}",
                narration = "Enter narration for this scene"
            )
        )

        refreshTimeline()
    }

    private fun refreshTimeline() {
        timeline.removeAllViews()

        timeline.addView(
            label("VIDEO TRACK • ${videoClips.size} CLIPS")
        )

        if (videoClips.isEmpty()) {
            timeline.addView(trackBlock("No video clips imported"))
        }

        videoClips.forEachIndexed { index, clip ->

            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(10, 10, 10, 10)
                setBackgroundColor(Color.rgb(34, 46, 72))
            }

            item.addView(
                TextView(this).apply {
                    text = "${index + 1}. ${clip.title}"
                    textSize = 15f
                    setTextColor(cyan)
                }
            )

            item.addView(
                TextView(this).apply {
                    text = "Duration: ${clip.durationMs / 1000}s\n" +
                        "Trim: ${clip.trimStartMs / 1000}s - " +
                        "${clip.trimEndMs / 1000}s"
                    textSize = 12f
                    setTextColor(white)
                }
            )

            val controls = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }

            controls.addView(smallButton("TRIM") {
                showClipTrimDialog(index)
            })

            controls.addView(smallButton("UP") {
                moveVideoClip(index, -1)
            })

            controls.addView(smallButton("DOWN") {
                moveVideoClip(index, 1)
            })

            controls.addView(smallButton("DELETE") {
                videoClips.removeAt(index)

                videoUri = videoClips.firstOrNull()?.uri

                if (videoUri != null) {
                    playVideo(videoUri!!)
                } else {
                    player?.stop()
                }

                refreshTimeline()
                setStatus("Video clip deleted")
            })

            item.addView(controls)

            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )

            params.setMargins(0, dp(6), 0, dp(6))
            timeline.addView(item, params)
        }

        timeline.addView(label("MUSIC TRACK"))

        timeline.addView(
            trackBlock(
                if (musicUri == null)
                    "No music selected"
                else
                    "Background music imported"
            )
        )

        timeline.addView(label("SCENE TRACK"))

        scenes.forEachIndexed { index, scene ->

            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(10, 10, 10, 10)
                setBackgroundColor(Color.rgb(34, 46, 72))
            }

            item.addView(
                TextView(this).apply {
                    text = "${index + 1}. ${scene.title}"
                    textSize = 15f
                    setTextColor(cyan)
                }
            )

            item.addView(
                TextView(this).apply {
                    text = scene.narration
                    textSize = 13f
                    setTextColor(white)
                    maxLines = 3
                }
            )

            val controls = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }

            controls.addView(smallButton("EDIT") {
                editScene(index)
            })

            controls.addView(smallButton("DUPLICATE") {
                duplicateScene(index)
            })

            controls.addView(smallButton("SPLIT") {
                splitScene(index)
            })

            controls.addView(smallButton("UP") {
                moveScene(index, -1)
            })

            controls.addView(smallButton("DOWN") {
                moveScene(index, 1)
            })

            controls.addView(smallButton("DELETE") {
                scenes.removeAt(index)
                refreshTimeline()
            })

            item.addView(controls)

            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )

            params.setMargins(0, dp(6), 0, dp(6))
            timeline.addView(item, params)
        }
    }

    private fun moveVideoClip(index: Int, direction: Int) {
        val newIndex = index + direction

        if (newIndex !in videoClips.indices) return

        val clip = videoClips.removeAt(index)
        videoClips.add(newIndex, clip)

        refreshTimeline()
        setStatus("Video clip order updated")
    }

    private fun showClipTrimDialog(index: Int) {
        if (index !in videoClips.indices) return

        val clip = videoClips[index]

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 12, 24, 12)
        }

        val startInput = EditText(this).apply {
            hint = "Start time in seconds"
            inputType = InputType.TYPE_CLASS_NUMBER or
                InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText((clip.trimStartMs / 1000.0).toString())
        }

        val endInput = EditText(this).apply {
            hint = "End time in seconds"
            inputType = InputType.TYPE_CLASS_NUMBER or
                InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText((clip.trimEndMs / 1000.0).toString())
        }

        layout.addView(startInput)
        layout.addView(endInput)

        AlertDialog.Builder(this)
            .setTitle("Trim ${clip.title}")
            .setView(layout)
            .setPositiveButton("APPLY") { _, _ ->

                val start = startInput.text.toString()
                    .toDoubleOrNull() ?: -1.0

                val end = endInput.text.toString()
                    .toDoubleOrNull() ?: -1.0

                val startMs = (start * 1000).toLong()
                val endMs = (end * 1000).toLong()

                if (
                    startMs < 0L ||
                    endMs <= startMs ||
                    endMs > clip.durationMs
                ) {
                    toast("Invalid trim range")
                    return@setPositiveButton
                }

                clip.trimStartMs = startMs
                clip.trimEndMs = endMs

                refreshTimeline()
                setStatus("${clip.title} trim applied")
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun duplicateScene(index: Int) {
        if (index !in scenes.indices) return

        val original = scenes[index]

        val copy = Scene(
            title = original.title + " Copy",
            narration = original.narration,
            visual = original.visual,
            clip = original.clip,
            trimStartMs = original.trimStartMs,
            trimEndMs = original.trimEndMs
        )

        scenes.add(index + 1, copy)
        refreshTimeline()
        setStatus("Scene duplicated")
    }

    private fun splitScene(index: Int) {
        if (index !in scenes.indices) return

        val original = scenes[index]

        val words = original.narration
            .trim()
            .split(Regex("\\s+"))

        if (words.size < 2) {
            toast("Scene narration is too short to split")
            return
        }

        val middle = words.size / 2

        original.narration = words.take(middle).joinToString(" ")

        val secondScene = Scene(
            title = original.title + " Part 2",
            narration = words.drop(middle).joinToString(" "),
            visual = original.visual,
            clip = original.clip
        )

        scenes.add(index + 1, secondScene)

        refreshTimeline()
        setStatus("Scene split successfully")
    }

    private fun editScene(index: Int) {
        if (index !in scenes.indices) return

        val scene = scenes[index]

        val input = EditText(this).apply {
            setText(scene.narration)
            setTextColor(Color.BLACK)
            minLines = 4
        }

        AlertDialog.Builder(this)
            .setTitle("Edit ${scene.title}")
            .setView(input)
            .setPositiveButton("SAVE") { _, _ ->
                scene.narration = input.text.toString()
                refreshTimeline()
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun moveScene(index: Int, direction: Int) {
        val newIndex = index + direction

        if (newIndex !in scenes.indices) return

        val scene = scenes.removeAt(index)
        scenes.add(newIndex, scene)

        refreshTimeline()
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

        val folder = File(
            getExternalFilesDir(Environment.DIRECTORY_MUSIC),
            "AURIX"
        )

        if (!folder.exists()) folder.mkdirs()

        val output = File(folder, "aurix_narration.wav")

        tts.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {

                override fun onStart(utteranceId: String?) {}

                override fun onDone(utteranceId: String?) {
                    runOnUiThread {
                        if (output.exists() && output.length() > 0) {
                            voiceUri = Uri.fromFile(output)
                            setStatus("Hindi narration ready for export")
                            toast("Voice audio ready")
                            refreshTimeline()
                        } else {
                            setStatus("Narration file was not created")
                        }
                    }
                }

                override fun onError(utteranceId: String?) {
                    runOnUiThread {
                        setStatus("Narration generation failed")
                    }
                }
            }
        )

        val result = tts.synthesizeToFile(
            text,
            null,
            output,
            "aurix_narration"
        )

        if (result == TextToSpeech.SUCCESS) {
            setStatus("Generating Hindi narration...")
        } else {
            toast("TTS generation could not start")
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

        val folder = File(
            getExternalFilesDir(Environment.DIRECTORY_MOVIES),
            "AURIX"
        )

        if (!folder.exists()) folder.mkdirs()

        val output = File(
            folder,
            "AURIX_${System.currentTimeMillis()}.mp4"
        )

        try {
            val videoItems = videoClips.map { clip ->

                val clipping =
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.trimStartMs)
                        .setEndPositionMs(clip.trimEndMs)
                        .build()

                val mediaItem = MediaItem.Builder()
                    .setUri(clip.uri)
                    .setClippingConfiguration(clipping)
                    .build()

                EditedMediaItem.Builder(mediaItem).build()
            }

            val sequences = ArrayList<EditedMediaItemSequence>()

            // VIDEO TRACK: clips in timeline order
            sequences.add(
                EditedMediaItemSequence(videoItems)
            )

            // VOICE TRACK
            voiceUri?.let { uri ->
                val voiceItem = EditedMediaItem.Builder(
                    MediaItem.fromUri(uri)
                ).build()

                sequences.add(
                    EditedMediaItemSequence(
                        listOf(voiceItem),
                        false
                    )
                )
            }

            // MUSIC TRACK
            musicUri?.let { uri ->
                val musicItem = EditedMediaItem.Builder(
                    MediaItem.fromUri(uri)
                ).build()

                sequences.add(
                    EditedMediaItemSequence(
                        listOf(musicItem),
                        true
                    )
                )
            }

            val composition = Composition.Builder(sequences).build()

            transformer = Transformer.Builder(this)
                .addListener(object : Transformer.Listener {

                    override fun onCompleted(
                        composition: Composition,
                        exportResult: ExportResult
                    ) {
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

            setStatus("Combining ${videoClips.size} video clips...")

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

        exportFile?.let {
            if (it.exists()) it.delete()
        }

        exportFile = null

        exportProgress.progress = 0
        exportProgressText.text = "Export cancelled"

        setStatus("Export cancelled")
        toast("Export cancelled")
    }

    private fun label(value: String): TextView {
        return TextView(this).apply {
            text = value
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(4, 8, 4, 8)
        }
    }

    private fun trackBlock(value: String): TextView {
        return TextView(this).apply {
            text = value
            textSize = 14f
            setTextColor(white)
            setPadding(12, 14, 12, 14)
            setBackgroundColor(Color.rgb(35, 48, 75))
        }
    }

    private fun edit(hintText: String): EditText {
        return EditText(this).apply {
            hint = hintText
            setTextColor(white)
            setHintTextColor(Color.GRAY)
            textSize = 15f
            setPadding(12, 10, 12, 10)
            setBackgroundColor(panel)
        }
    }

    private fun actionButton(
        title: String,
        action: () -> Unit
    ): Button {
        return Button(this).apply {
            text = title
            setTextColor(Color.BLACK)
            textSize = 12f
            setBackgroundColor(cyan)
            isAllCaps = false
            setOnClickListener { action() }

            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            )

            params.setMargins(0, dp(5), 0, dp(5))
            layoutParams = params
        }
    }

    private fun smallButton(
        title: String,
        action: () -> Unit
    ): Button {
        return Button(this).apply {
            text = title
            textSize = 10f
            isAllCaps = false
            setOnClickListener { action() }
        }
    }

    private fun setStatus(message: String) {
        runOnUiThread {
            if (::status.isInitialized) {
                status.text = message
            }
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private fun sectionTitle(value: String): TextView {
        return TextView(this).apply {
            text = value
            textSize = 17f
            setTextColor(cyan)
            setPadding(4, 20, 4, 10)
        }
    }

    override fun onInit(result: Int) {
        if (result == TextToSpeech.SUCCESS) {
            val languageResult = tts.setLanguage(Locale("hi", "IN"))

            if (
                languageResult == TextToSpeech.LANG_MISSING_DATA ||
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

        if (exporting) {
            transformer?.cancel()
        }

        exportHandler.removeCallbacks(progressRunnable)
        transformer = null

        tts.stop()
        tts.shutdown()

        super.onDestroy()
    }
}
