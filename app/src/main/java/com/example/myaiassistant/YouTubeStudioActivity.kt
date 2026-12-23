package com.example.myaiassistant

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaItem.ClippingConfiguration
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.transformer.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

@OptIn(UnstableApi::class)
class YouTubeStudioActivity : Activity(), TextToSpeech.OnInitListener {

    data class Scene(
        var title: String,
        var narration: String,
        var visual: String,
        var clipUri: String? = null,
        var trimStartMs: Long = 0L,
        var trimEndMs: Long = 0L
    )

    private val scenes = mutableListOf<Scene>()
    private val prefs by lazy { getSharedPreferences("aurix_youtube_studio", MODE_PRIVATE) }

    private val bg = Color.rgb(5, 9, 20)
    private val panel = Color.rgb(13, 22, 40)
    private val panel2 = Color.rgb(18, 32, 55)
    private val cyan = Color.rgb(67, 220, 255)
    private val violet = Color.rgb(145, 111, 255)
    private val white = Color.WHITE
    private val muted = Color.rgb(153, 174, 201)

    private lateinit var topic: EditText
    private lateinit var script: EditText
    private lateinit var title: EditText
    private lateinit var description: EditText
    private lateinit var tags: EditText
    private lateinit var status: TextView
    private lateinit var sceneList: LinearLayout
    private lateinit var timeline: LinearLayout
    private lateinit var playerView: PlayerView
    private lateinit var musicLabel: TextView
    private lateinit var previewButton: Button
    private lateinit var exportButton: Button
    private lateinit var playheadLabel: TextView

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var previewVideo: ExoPlayer? = null
    private var previewVoice: ExoPlayer? = null
    private var previewMusic: ExoPlayer? = null
    private var musicUri: String? = null
    private var videoVolume = 0.25f
    private var voiceVolume = 1f
    private var musicVolume = 0.35f
    private var speechRate = 1f
    private var speechPitch = 1f
    private var pendingScene = -1
    private var transformer: Transformer? = null
    private var exporting = false
    private var outputFile: File? = null
    private var generatedFiles = mutableListOf<File>()
    private var dragFrom = -1
    private var playheadMs = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = Color.BLACK
        videoVolume = prefs.getFloat("video_volume", 0.25f)
        voiceVolume = prefs.getFloat("narration_volume", 1f)
        musicVolume = prefs.getFloat("music_volume", 0.35f)
        speechRate = prefs.getFloat("speech_rate", 1f)
        speechPitch = prefs.getFloat("speech_pitch", 1f)
        musicUri = prefs.getString("music_uri", null)
        tts = TextToSpeech(this, this)
        buildUi()
        restoreDraft()
        renderScenes()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(16))
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = gradient(intArrayOf(Color.rgb(17, 29, 51), Color.rgb(7, 13, 27)), Color.rgb(38, 93, 132))
        }
        previewButton = button("▶ PREVIEW", true) { buildPreview() }
        exportButton = button("EXPORT MP4", false) { exportFinal() }
        dock.addView(previewButton, LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginEnd = dp(6) })
        dock.addView(exportButton, LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginStart = dp(6) })
        root.addView(dock, LinearLayout.LayoutParams(-1, dp(68)))
        setContentView(root)

        content.addView(text("AURIX  /  CREATOR SYSTEM", 11f, cyan, true))
        content.addView(text("STUDIO PRO", 29f, white, true))
        content.addView(text("RAHASYA UNLIMITED  •  MULTI-TRACK EDITOR", 10f, muted).apply {
            setPadding(0, 0, 0, dp(16))
        })

        section(content, "01  PROJECT")
        val project = card()
        topic = field("Video topic", 1)
        project.addView(topic, full().apply { bottomMargin = dp(7) })
        val projectActions = row()
        projectActions.addView(button("✦ AI SCRIPT", true) {
            if (topic.text.isNullOrBlank()) topic.error = "Enter topic"
            else {
                val prompt = "Create a compelling 50-60 second Hindi YouTube Shorts script for RAHASYA UNLIMITED about: ${topic.text}. Use HOOK, INTRO, FACT 1, FACT 2, FACT 3, ENDING. Natural spoken Hindi, do not invent facts, mark uncertainty."
                gemini(prompt) {
                    script.setText(it)
                    saveDraft()
                    setStatus("AI script ready. Verify facts before publishing.")
                }
            }
        }, 0, 1f)
        projectActions.addView(button("NEW PROJECT", false) { confirmNewProject() }, 0, 1f)
        project.addView(projectActions, full())
        val projectSave = row()
        projectSave.addView(button("SAVE PROJECT", false) { saveProject() }, 0, 1f)
        projectSave.addView(button("LOAD PROJECT", false) { loadProject() }, 0, 1f)
        project.addView(projectSave, full().apply { topMargin = dp(6) })
        content.addView(project, full().apply { bottomMargin = dp(13) })

        section(content, "02  SCRIPT & NARRATION")
        val scriptCard = card()
        script = field("Write or generate your Hindi narration...", 5).apply { gravity = Gravity.TOP }
        scriptCard.addView(script, full())
        val scriptActions = row()
        scriptActions.addView(button("LISTEN", false) { speakScript() }, 0, 1f)
        scriptActions.addView(button("DOWNLOAD VOICE", false) { downloadNarration() }, 0, 1f)
        scriptActions.addView(button("CLEAR", false) { script.text.clear(); saveDraft() }, 0, .7f)
        scriptCard.addView(scriptActions, full().apply { topMargin = dp(7) })
        content.addView(scriptCard, full().apply { bottomMargin = dp(13) })

        section(content, "03  EDITOR PREVIEW")
        val previewCard = card()
        playerView = PlayerView(this).apply {
            useController = true
            setBackgroundColor(Color.BLACK)
            player = null
        }
        previewCard.addView(playerView, LinearLayout.LayoutParams(-1, dp(255)))
        val transport = row()
        transport.addView(button("▶ PLAY", false) { playPreview() }, 0, 1f)
        transport.addView(button("Ⅱ PAUSE", false) { pausePreview() }, 0, 1f)
        transport.addView(button("■ STOP", false) { stopPreview() }, 0, 1f)
        previewCard.addView(transport, full().apply { topMargin = dp(7) })
        previewCard.addView(text("Preview plays the selected video sequence with parallel voice/music tracks. Fine frame sync depends on source clips and narration lengths.", 10f, muted).apply {
            setPadding(0, dp(8), 0, 0)
        }, full())
        content.addView(previewCard, full().apply { bottomMargin = dp(13) })

        section(content, "04  MULTI-TRACK TIMELINE")
        val timelineCard = card()
        playheadLabel = text("PLAYHEAD 00:00", 10f, cyan, true)
        timelineCard.addView(playheadLabel, full())
        timeline = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        timelineCard.addView(timeline, full().apply { topMargin = dp(8) })
        val tools = row()
        tools.addView(button("+ ADD SCENE", true) { addScene() }, 0, 1f)
        tools.addView(button("GENERATE SCENES", false) { generateScenes() }, 0, 1f)
        timelineCard.addView(tools, full().apply { topMargin = dp(8) })
        val musicTools = row()
        musicTools.addView(button("＋ IMPORT MUSIC", false) { pickMusic() }, 0, 1f)
        musicTools.addView(button("DOWNLOAD MUSIC", false) { copyMusicToDownloads() }, 0, 1f)
        musicTools.addView(button("REMOVE", false) { removeMusic() }, 0, .7f)
        timelineCard.addView(musicTools, full().apply { topMargin = dp(7) })
        musicLabel = text("No music selected", 10f, muted).apply { setPadding(0, dp(7), 0, 0) }
        timelineCard.addView(musicLabel, full())
        content.addView(timelineCard, full().apply { bottomMargin = dp(13) })

        section(content, "05  SCENE / CLIP BIN")
        val sceneCard = card()
        sceneList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sceneCard.addView(sceneList, full())
        content.addView(sceneCard, full().apply { bottomMargin = dp(13) })

        section(content, "06  AUDIO MIXER")
        val audio = card()
        addVolume(audio, "Original video", videoVolume) {
            videoVolume = it
            previewVideo?.volume = it
            prefs.edit().putFloat("video_volume", it).apply()
        }
        addVolume(audio, "Narration", voiceVolume) {
            voiceVolume = it
            previewVoice?.volume = it
            prefs.edit().putFloat("narration_volume", it).apply()
        }
        addVolume(audio, "Background music", musicVolume) {
            musicVolume = it
            previewMusic?.volume = it
            prefs.edit().putFloat("music_volume", it).apply()
        }
        audio.addView(text("Voice speed", 10f, muted, true), full().apply { topMargin = dp(8) })
        audio.addView(slider(50, 150, speechRate) {
            speechRate = it; tts?.setSpeechRate(it); prefs.edit().putFloat("speech_rate", it).apply()
        }, full())
        audio.addView(text("Voice pitch", 10f, muted, true), full())
        audio.addView(slider(50, 150, speechPitch) {
            speechPitch = it; tts?.setPitch(it); prefs.edit().putFloat("speech_pitch", it).apply()
        }, full())
        audio.addView(button("GENERATE SCENE NARRATION", false) { generateSceneAudio() }, full().apply { topMargin = dp(8) })
        content.addView(audio, full().apply { bottomMargin = dp(13) })

        section(content, "07  YOUTUBE PUBLISH DETAILS")
        val publish = card()
        title = field("Video title", 1)
        description = field("Description", 3)
        tags = field("Tags separated by commas", 2)
        publish.addView(text("TITLE", 9f, cyan, true), full())
        publish.addView(title, full())
        publish.addView(text("DESCRIPTION", 9f, cyan, true), full().apply { topMargin = dp(7) })
        publish.addView(description, full())
        publish.addView(text("TAGS", 9f, cyan, true), full().apply { topMargin = dp(7) })
        publish.addView(tags, full())
        publish.addView(button("SAVE PUBLISH DETAILS", false) {
            prefs.edit().putString("publish_title", title.text.toString())
                .putString("publish_description", description.text.toString())
                .putString("publish_tags", tags.text.toString()).apply()
            toast("Publish details saved")
        }, full().apply { topMargin = dp(8) })
        content.addView(publish, full().apply { bottomMargin = dp(13) })

        section(content, "08  PRODUCTION STATUS")
        status = text("Ready. Add clips to the timeline.", 11f, muted).apply {
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = shape(panel2, 12, Color.rgb(38, 75, 112))
        }
        content.addView(status, full())
    }

    private fun renderScenes() {
        if (!::sceneList.isInitialized) return
        sceneList.removeAllViews()
        scenes.forEachIndexed { index, scene ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(9), dp(10), dp(9))
                background = shape(panel2, 12, Color.rgb(34, 70, 105))
                tag = index
                setOnLongClickListener {
                    dragFrom = index
                    val clip = android.content.ClipData.newPlainText("scene_index", index.toString())
                    if (Build.VERSION.SDK_INT >= 24) startDragAndDrop(clip, View.DragShadowBuilder(this), this, 0)
                    else startLegacyDrag(this, clip)
                    true
                }
                setOnDragListener { _, event ->
                    if (event.action == android.view.DragEvent.ACTION_DROP) {
                        val target = tag as Int
                        if (dragFrom in scenes.indices && target in scenes.indices && dragFrom != target) {
                            val moved = scenes.removeAt(dragFrom)
                            scenes.add(target, moved)
                            renderScenes()
                        }
                    }
                    true
                }
            }
            val heading = row()
            heading.addView(text("${index + 1}. ${scene.title}", 12f, white, true), LinearLayout.LayoutParams(0, -2, 1f))
            heading.addView(text(if (scene.clipUri.isNullOrBlank()) "NO VIDEO" else "VIDEO READY", 9f,
                if (scene.clipUri.isNullOrBlank()) Color.rgb(255, 185, 90) else Color.rgb(100, 235, 180), true))
            item.addView(heading, full())
            val duration = if (scene.clipUri.isNullOrBlank()) "No clip" else {
                val end = if (scene.trimEndMs > 0) scene.trimEndMs else duration(Uri.parse(scene.clipUri!!))
                "VIDEO  •  ${formatTime(scene.trimStartMs)} – ${formatTime(end)}"
            }
            item.addView(text(duration, 9f, muted).apply { setPadding(0, dp(4), 0, dp(5)) }, full())
            val actions = row()
            actions.addView(button("EDIT", false) { editScene(index) }, 0, 1f)
            actions.addView(button("CLIP", false) { pendingScene = index; pickVideo() }, 0, 1f)
            actions.addView(button("TRIM", false) { trimScene(index) }, 0, 1f)
            actions.addView(button("SPLIT", false) { splitScene(index) }, 0, 1f)
            actions.addView(button("✕", false) { removeScene(index) }, 0, .55f)
            item.addView(actions, full())
            sceneList.addView(item, full().apply { bottomMargin = dp(7) })
        }
        renderTimeline()
    }

    private fun renderTimeline() {
        if (!::timeline.isInitialized) return
        timeline.removeAllViews()
        addTrack("VIDEO", scenes.mapIndexed { i, s -> if (s.clipUri.isNullOrBlank()) "＋ CLIP ${i + 1}" else "▰ ${i + 1}  ${s.title}" }) { i ->
            if (i in scenes.indices) { playheadMs = scenes.take(i).sumOf { sceneDuration(it) }; playheadLabel.text = "PLAYHEAD ${formatTime(playheadMs)}"; editScene(i) }
        }
        addTrack("VOICE", scenes.mapIndexed { i, s -> if (s.narration.isBlank()) "＋ VOICE ${i + 1}" else "♫ VOICE ${i + 1}" }) { i -> if (i in scenes.indices) editScene(i) }
        addTrack("TEXT", scenes.mapIndexed { i, s -> if (s.title.isBlank()) "＋ TEXT" else "T ${i + 1}: ${s.title}" }) { i -> if (i in scenes.indices) editScene(i) }
        val musicName = if (musicUri == null) "＋ IMPORT MUSIC" else "♫ MUSIC TRACK"
        addTrack("MUSIC", listOf(musicName)) { pickMusic() }
        if (::musicLabel.isInitialized) {
            musicLabel.text = musicUri?.let { "Imported: ${Uri.parse(it).lastPathSegment ?: "audio file"}" } ?: "No music selected"
        }
    }

    private fun addTrack(name: String, labels: List<String>, click: (Int) -> Unit) {
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        line.addView(text(name, 9f, cyan, true), LinearLayout.LayoutParams(dp(48), dp(48)))
        val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        labels.forEachIndexed { i, label ->
            val blockColor = when (name) {
                "VIDEO" -> Color.rgb(21, 91, 119)
                "VOICE" -> Color.rgb(65, 58, 125)
                "TEXT" -> Color.rgb(100, 69, 117)
                else -> Color.rgb(35, 100, 82)
            }
            strip.addView(Button(this).apply {
                text = label
                textSize = 9f
                isAllCaps = false
                setTextColor(white)
                background = shape(blockColor, 8, cyan)
                setOnClickListener { click(i) }
                setOnLongClickListener {
                    playheadMs = scenes.take(i.coerceAtMost(scenes.size)).sumOf { sceneDuration(it) }
                    playheadLabel.text = "PLAYHEAD ${formatTime(playheadMs)}"
                    true
                }
            }, LinearLayout.LayoutParams(dp(if (name == "MUSIC") 220 else 116), dp(40)).apply { marginEnd = dp(5) })
        }
        val horizontal = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(strip) }
        line.addView(horizontal, LinearLayout.LayoutParams(0, dp(48), 1f))
        timeline.addView(line, full())
    }

    private fun editScene(index: Int) {
        if (index !in scenes.indices) return
        val scene = scenes[index]
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(4), dp(10), 0) }
        val name = field("Scene title", 1).apply { setText(scene.title) }
        val narration = field("Narration text", 4).apply { setText(scene.narration); gravity = Gravity.TOP }
        val visual = field("Visual prompt", 3).apply { setText(scene.visual); gravity = Gravity.TOP }
        box.addView(text("SCENE TITLE", 9f, cyan, true)); box.addView(name, full())
        box.addView(text("NARRATION", 9f, cyan, true)); box.addView(narration, full())
        box.addView(text("VISUAL PROMPT", 9f, cyan, true)); box.addView(visual, full())
        box.addView(button(if (scene.clipUri == null) "CHOOSE VIDEO CLIP" else "CHANGE VIDEO CLIP", true) {
            pendingScene = index; pickVideo()
        }, full())
        AlertDialog.Builder(this).setTitle("EDIT SCENE ${index + 1}").setView(box)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("SAVE") { _, _ ->
                scene.title = name.text.toString().ifBlank { "Scene ${index + 1}" }
                scene.narration = narration.text.toString()
                scene.visual = visual.text.toString()
                renderScenes()
                saveDraft()
            }.show()
    }

    private fun trimScene(index: Int) {
        if (index !in scenes.indices) return
        val scene = scenes[index]
        val uri = scene.clipUri ?: run { toast("Attach a video first"); return }
        val total = duration(Uri.parse(uri))
        if (total <= 0L) { toast("Cannot read clip duration"); return }
        val start = EditText(this).apply { inputType = 2; setText(scene.trimStartMs.toString()); hint = "Start (milliseconds)" }
        val end = EditText(this).apply { inputType = 2; setText((if (scene.trimEndMs > 0) scene.trimEndMs else total).toString()); hint = "End (milliseconds)" }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), 0) }
        box.addView(text("Source duration: ${formatTime(total)}", 11f, muted))
        box.addView(text("Start time (ms)", 10f, cyan)); box.addView(start, full())
        box.addView(text("End time (ms)", 10f, cyan)); box.addView(end, full())
        AlertDialog.Builder(this).setTitle("TRIM CLIP ${index + 1}").setView(box)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("APPLY") { _, _ ->
                val a = start.text.toString().toLongOrNull() ?: 0L
                val b = end.text.toString().toLongOrNull() ?: total
                if (a >= 0 && b > a && b <= total) {
                    scene.trimStartMs = a; scene.trimEndMs = b
                    renderScenes(); setStatus("Trim range updated. Export will use this range.")
                } else toast("Invalid trim range")
            }.show()
    }

    private fun splitScene(index: Int) {
        if (index !in scenes.indices) return
        val original = scenes[index]
        val uri = original.clipUri ?: run { toast("Attach a video first"); return }
        val total = duration(Uri.parse(uri))
        val start = original.trimStartMs
        val end = if (original.trimEndMs > 0) original.trimEndMs else total
        if (end - start < 1000L) { toast("Clip is too short to split"); return }
        val middle = start + (end - start) / 2
        val second = original.copy(title = "${original.title} (Part 2)", trimStartMs = middle, trimEndMs = end)
        original.title = "${original.title} (Part 1)"
        original.trimEndMs = middle
        scenes.add(index + 1, second)
        renderScenes()
        setStatus("Clip split into two timeline segments.")
    }

    private fun removeScene(index: Int) {
        if (index !in scenes.indices) return
        scenes.removeAt(index)
        renderScenes()
        setStatus("Scene removed.")
    }

    @Suppress("DEPRECATION")
    private fun startLegacyDrag(view: View, clip: android.content.ClipData) {
        view.startDrag(clip, View.DragShadowBuilder(view), view, 0)
    }

    private fun moveScene(index: Int, delta: Int) {
        val target = index + delta
        if (index !in scenes.indices || target !in scenes.indices) return
        val s = scenes.removeAt(index); scenes.add(target, s); renderScenes()
    }

    private fun generateScenes() {
        val lines = script.text.toString().lines().map { it.trim() }.filter { it.isNotBlank() }
        if (lines.isEmpty()) { toast("Pehle script likho"); return }
        scenes.clear()
        val chunkSize = ((lines.size + 5) / 6).coerceAtLeast(1)
        lines.chunked(chunkSize).forEachIndexed { i, chunk ->
            val narration = chunk.joinToString("\n")
            scenes.add(Scene("Scene ${i + 1}", narration, "Cinematic vertical footage illustrating: $narration"))
        }
        renderScenes()
        setStatus("${scenes.size} scenes created. Attach clips to video track.")
    }

    private fun addScene() {
        scenes.add(Scene("Scene ${scenes.size + 1}", "", "Cinematic vertical footage"))
        renderScenes()
    }

    private fun pickVideo() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "video/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, 2101)
    }

    private fun pickMusic() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "audio/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, 2102)
    }

    @Deprecated("Document picker compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
        when (requestCode) {
            2101 -> if (pendingScene in scenes.indices) {
                scenes[pendingScene].clipUri = uri.toString()
                scenes[pendingScene].trimStartMs = 0L
                scenes[pendingScene].trimEndMs = 0L
                renderScenes()
                setStatus("Video attached to ${scenes[pendingScene].title}")
            }
            2102 -> {
                musicUri = uri.toString()
                prefs.edit().putString("music_uri", musicUri).apply()
                renderTimeline()
                setStatus("Music imported.")
            }
        }
        pendingScene = -1
    }

    private fun buildPreview() {
        val selected = scenes.filter { !it.clipUri.isNullOrBlank() }
        if (selected.isEmpty()) { toast("Attach at least one video clip"); return }
        val voiceScenes = selected.filter { it.narration.isNotBlank() }
        if (voiceScenes.isNotEmpty() && !ttsReady) { toast("Hindi TTS is not ready"); return }
        setStatus("Preparing preview tracks...")
        if (voiceScenes.isEmpty()) startPlayers(emptyList())
        else synthesizeScenes(voiceScenes, 0, mutableListOf()) { files ->
            runOnUiThread {
                if (files == null) setStatus("Narration generation failed")
                else { generatedFiles = files.toMutableList(); startPlayers(files) }
            }
        }
    }

    private fun startPlayers(voiceFiles: List<File>) {
        try {
            releasePreviewPlayers()
            val selected = scenes.filter { !it.clipUri.isNullOrBlank() }
            val videoItems = selected.map { scene -> clippedMediaItem(scene) }
            previewVideo = ExoPlayer.Builder(this).build().apply {
                volume = videoVolume; setMediaItems(videoItems); prepare()
            }
            playerView.player = previewVideo
            if (voiceFiles.isNotEmpty()) previewVoice = ExoPlayer.Builder(this).build().apply {
                volume = voiceVolume
                setMediaItems(voiceFiles.map { MediaItem.fromUri(Uri.fromFile(it)) })
                prepare()
            }
            musicUri?.let { uri ->
                previewMusic = ExoPlayer.Builder(this).build().apply {
                    volume = musicVolume; repeatMode = ExoPlayer.REPEAT_MODE_ONE
                    setMediaItem(MediaItem.fromUri(Uri.parse(uri))); prepare()
                }
            }
            playPreview()
            setStatus("Preview ready. Voice/music start alongside the video sequence; track timing is approximate.")
        } catch (e: Exception) { setStatus("Preview error: ${e.message}") }
    }

    private fun clippedMediaItem(scene: Scene): MediaItem {
        val uri = Uri.parse(scene.clipUri!!)
        val fullDuration = duration(uri)
        val end = if (scene.trimEndMs > 0) scene.trimEndMs else fullDuration
        if (fullDuration <= 0L || (scene.trimStartMs == 0L && end <= 0L)) {
            return MediaItem.fromUri(uri)
        }
        return MediaItem.Builder().setUri(uri).setClippingConfiguration(
            ClippingConfiguration.Builder().setStartPositionMs(scene.trimStartMs)
                .setEndPositionMs(end).build()
        ).build()
    }

    private fun playPreview() { previewVideo?.play(); previewVoice?.play(); previewMusic?.play() }
    private fun pausePreview() { previewVideo?.pause(); previewVoice?.pause(); previewMusic?.pause() }
    private fun stopPreview() {
        previewVideo?.pause(); previewVoice?.pause(); previewMusic?.pause()
        previewVideo?.seekTo(0); previewVoice?.seekTo(0); previewMusic?.seekTo(0)
    }

    private fun releasePreviewPlayers() {
        if (::playerView.isInitialized) playerView.player = null
        previewVideo?.release(); previewVoice?.release(); previewMusic?.release()
        previewVideo = null; previewVoice = null; previewMusic = null
    }

    private fun synthesizeScenes(list: List<Scene>, pos: Int, files: MutableList<File>, done: (List<File>?) -> Unit) {
        if (pos >= list.size) { done(files); return }
        val scene = list[pos]
        val index = scenes.indexOf(scene)
        val file = File(cacheDir, "aurix_voice_${System.currentTimeMillis()}_$index.wav")
        val id = "aurix_${System.currentTimeMillis()}_$index"
        tts?.setSpeechRate(speechRate); tts?.setPitch(speechPitch)
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {}
            override fun onDone(utteranceId: String) {
                if (utteranceId == id) {
                    runOnUiThread {
                        files.add(file)
                        synthesizeScenes(list, pos + 1, files, done)
                    }
                }
            }
            override fun onError(utteranceId: String) {
                if (utteranceId == id) runOnUiThread { done(null) }
            }
        })
        if (tts?.synthesizeToFile(scene.narration, Bundle(), file, id) != TextToSpeech.SUCCESS) done(null)
    }

    private fun generateSceneAudio() {
        val list = scenes.filter { it.narration.isNotBlank() }
        if (list.isEmpty()) { toast("No scene narration"); return }
        if (!ttsReady) { toast("Hindi TTS not ready"); return }
        setStatus("Generating narration...")
        synthesizeScenes(list, 0, mutableListOf()) { files ->
            runOnUiThread {
                if (files == null) setStatus("Narration generation failed")
                else { generatedFiles = files.toMutableList(); setStatus("${files.size} voice tracks generated") }
            }
        }
    }

    private fun exportFinal() {
        if (exporting) { toast("Export already running"); return }
        val selected = scenes.filter { !it.clipUri.isNullOrBlank() }
        if (selected.isEmpty()) { toast("Add at least one video clip"); return }
        val voiceScenes = selected.filter { it.narration.isNotBlank() }
        if (voiceScenes.isNotEmpty() && voiceScenes.size != selected.size) {
            AlertDialog.Builder(this).setTitle("NARRATION MISSING")
                .setMessage("Some selected clips have no narration. Continue without narration?")
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("CONTINUE") { _, _ -> runExport(selected, emptyList()) }.show()
            return
        }
        if (voiceScenes.isEmpty()) runExport(selected, emptyList())
        else {
            if (!ttsReady) { toast("Hindi TTS not ready"); return }
            setStatus("Generating narration for export...")
            synthesizeScenes(selected, 0, mutableListOf()) { files ->
                runOnUiThread {
                    if (files == null) setStatus("Narration generation failed")
                    else runExport(selected, files)
                }
            }
        }
    }

    private fun runExport(selected: List<Scene>, voiceFiles: List<File>) {
        try {
            exporting = true
            previewButton.isEnabled = false; exportButton.isEnabled = false
            val videoItems = selected.map { scene ->
                val item = clippedMediaItem(scene)
                EditedMediaItem.Builder(item).setRemoveAudio(false)
                    .setEffects(volumeEffects(videoVolume)).build()
            }
            val sequences = mutableListOf(EditedMediaItemSequence(videoItems))
            if (voiceFiles.isNotEmpty()) {
                sequences.add(EditedMediaItemSequence(voiceFiles.map {
                    EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(it)))
                        .setEffects(volumeEffects(voiceVolume)).build()
                }))
            }
            val totalDuration = selected.sumOf { sceneDuration(it) }
            musicUri?.let { uriString ->
                val musicDuration = duration(Uri.parse(uriString))
                if (musicDuration > 0 && totalDuration > 0) {
                    val items = mutableListOf<EditedMediaItem>()
                    var remaining = totalDuration
                    while (remaining > 0) {
                        val part = minOf(musicDuration, remaining)
                        val media = MediaItem.Builder().setUri(Uri.parse(uriString))
                            .setClippingConfiguration(ClippingConfiguration.Builder().setEndPositionMs(part).build()).build()
                        items.add(EditedMediaItem.Builder(media).setEffects(volumeEffects(musicVolume)).build())
                        remaining -= part
                    }
                    sequences.add(EditedMediaItemSequence(items))
                }
            }
            val composition = Composition.Builder(sequences).build()
            val out = File(cacheDir, "AURIX_Final_${System.currentTimeMillis()}.mp4")
            outputFile = out
            transformer = Transformer.Builder(this)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        runOnUiThread { saveExport(out) }
                    }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        runOnUiThread { finishExport("Export failed: ${exportException.message}") }
                    }
                }).build()
            setStatus("Rendering final MP4. Keep AURIX open...")
            transformer!!.start(composition, out.absolutePath)
        } catch (e: Exception) { finishExport("Export error: ${e.message}") }
    }

    private fun volumeEffects(value: Float): Effects {
        val processor = ChannelMixingAudioProcessor()
        val volume = value.coerceIn(0f, 1f)
        processor.putChannelMixingMatrix(ChannelMixingMatrix(1, 1, floatArrayOf(volume)))
        processor.putChannelMixingMatrix(ChannelMixingMatrix(2, 2, floatArrayOf(volume, 0f, 0f, volume)))
        return Effects(listOf(processor), emptyList())
    }

    private fun sceneDuration(scene: Scene): Long {
        val uri = scene.clipUri ?: return 0L
        val fullDuration = duration(Uri.parse(uri))
        val end = if (scene.trimEndMs > 0) scene.trimEndMs else fullDuration
        return (end - scene.trimStartMs).coerceAtLeast(0L)
    }

    private fun duration(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(this, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) { 0L } finally { retriever.release() }
    }

    private fun saveExport(file: File) {
        try {
            if (!file.exists() || file.length() == 0L) throw Exception("Empty output file")
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= 29) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/AURIX")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw Exception("Cannot create Gallery file")
            try {
                contentResolver.openOutputStream(uri)?.use { output ->
                    file.inputStream().use { input -> input.copyTo(output) }
                } ?: throw Exception("Cannot write output")
                if (Build.VERSION.SDK_INT >= 29) contentResolver.update(uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                contentResolver.delete(uri, null, null); throw e
            }
            file.delete()
            finishExport("Final video saved in Movies/AURIX")
        } catch (e: Exception) { finishExport("Save failed: ${e.message}") }
    }

    private fun finishExport(message: String) {
        exporting = false; transformer = null
        outputFile?.delete(); outputFile = null
        previewButton.isEnabled = true; exportButton.isEnabled = true
        setStatus(message); toast(message)
    }

    private fun gemini(prompt: String, done: (String) -> Unit) {
        val key = BuildConfig.GEMINI_API_KEY
        if (key.isBlank()) { setStatus("Gemini API key missing. Check GitHub Secrets."); return }
        setStatus("Gemini is working...")
        Thread {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; connectTimeout = 45000; readTimeout = 150000; doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("x-goog-api-key", key)
                }
                val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts",
                    JSONArray().put(JSONObject().put("text", prompt)))))
                    .put("generationConfig", JSONObject().put("temperature", 0.75).put("maxOutputTokens", 4096))
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val raw = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) throw Exception("Gemini API $code: $raw")
                val parts = JSONObject(raw).optJSONArray("candidates")?.optJSONObject(0)
                    ?.optJSONObject("content")?.optJSONArray("parts") ?: throw Exception("Empty Gemini response")
                val result = (0 until parts.length()).joinToString("\n") { parts.optJSONObject(it)?.optString("text").orEmpty() }.trim()
                if (result.isBlank()) throw Exception("Empty script")
                runOnUiThread { done(result) }
            } catch (e: Exception) {
                runOnUiThread { setStatus("Gemini failed: ${e.message}"); toast("AI request failed") }
            } finally { connection?.disconnect() }
        }.start()
    }

    private fun getNarration(): String = script.text.toString().lines().filter { line ->
        val value = line.trim()
        value.isNotBlank() && !value.startsWith("VISUAL", true) &&
            !value.startsWith("[VISUAL", true) && !value.startsWith("NOTE:", true)
    }.joinToString("\n").replace("**", "").replace("#", "").trim()

    private fun speakScript() {
        val narration = getNarration()
        if (narration.isBlank()) { toast("Script is empty"); return }
        if (!ttsReady) { toast("Hindi TTS not ready"); return }
        tts?.setSpeechRate(speechRate); tts?.setPitch(speechPitch)
        tts?.speak(narration, TextToSpeech.QUEUE_FLUSH, null, "aurix_script")
    }

    private fun downloadNarration() {
        val narration = getNarration()
        if (narration.isBlank() || !ttsReady) { toast("Script narration / Hindi TTS not ready"); return }
        val file = File(cacheDir, "AURIX_Narration_${System.currentTimeMillis()}.wav")
        val id = "download_${System.currentTimeMillis()}"
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {}
            override fun onDone(utteranceId: String) {
                if (utteranceId == id) runOnUiThread {
                    try { saveAudio(file); setStatus("Narration saved in Downloads/AURIX") }
                    catch (e: Exception) { setStatus("Audio save failed: ${e.message}") }
                }
            }
            override fun onError(utteranceId: String) { runOnUiThread { setStatus("TTS audio generation failed") } }
        })
        tts?.synthesizeToFile(narration, Bundle(), file, id)
        setStatus("Generating narration audio...")
    }

    private fun saveAudio(file: File) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/AURIX")
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw Exception("Cannot create download")
        contentResolver.openOutputStream(uri)?.use { output ->
            file.inputStream().use { input -> input.copyTo(output) }
        } ?: throw Exception("Cannot write audio")
        file.delete()
    }

    private fun copyMusicToDownloads() {
        val value = musicUri ?: run { toast("Import a music file first"); return }
        Thread {
            try {
                val source = contentResolver.openInputStream(Uri.parse(value)) ?: throw Exception("Cannot read imported audio")
                val name = "AURIX_Music_${System.currentTimeMillis()}.audio"
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                    if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/AURIX")
                }
                val outputUri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw Exception("Cannot create Downloads file")
                contentResolver.openOutputStream(outputUri)?.use { out -> source.use { it.copyTo(out) } }
                    ?: throw Exception("Cannot write file")
                runOnUiThread { toast("Imported music copied to Downloads/AURIX") }
            } catch (e: Exception) { runOnUiThread { toast("Music copy failed: ${e.message}") } }
        }.start()
    }

    private fun removeMusic() {
        musicUri = null
        previewMusic?.release(); previewMusic = null
        prefs.edit().remove("music_uri").apply()
        renderTimeline()
        setStatus("Music removed from this project.")
    }

    private fun saveDraft() {
        prefs.edit().putString("draft_topic", topic.text.toString())
            .putString("draft_script", script.text.toString()).apply()
    }

    private fun restoreDraft() {
        topic.setText(prefs.getString("draft_topic", ""))
        script.setText(prefs.getString("draft_script", ""))
        title.setText(prefs.getString("publish_title", ""))
        description.setText(prefs.getString("publish_description", ""))
        tags.setText(prefs.getString("publish_tags", ""))
    }

    private fun saveProject() {
        saveDraft()
        val sceneArray = JSONArray()
        scenes.forEach { s ->
            sceneArray.put(JSONObject().put("title", s.title).put("narration", s.narration)
                .put("visual", s.visual).put("clipUri", s.clipUri ?: "")
                .put("trimStartMs", s.trimStartMs).put("trimEndMs", s.trimEndMs))
        }
        val all = JSONArray(prefs.getString("saved_projects", "[]"))
        all.put(JSONObject().put("topic", topic.text.toString()).put("script", script.text.toString())
            .put("scenes", sceneArray).put("musicUri", musicUri ?: "")
            .put("title", title.text.toString()).put("description", description.text.toString())
            .put("tags", tags.text.toString()))
        prefs.edit().putString("saved_projects", all.toString()).apply()
        toast("Project saved")
    }

    private fun loadProject() {
        val all = JSONArray(prefs.getString("saved_projects", "[]"))
        if (all.length() == 0) { toast("No saved projects"); return }
        val names = Array(all.length()) { i -> "${i + 1}. ${all.getJSONObject(i).optString("topic", "Untitled")}" }
        AlertDialog.Builder(this).setTitle("LOAD PROJECT").setItems(names) { _, index ->
            val project = all.getJSONObject(index)
            releasePreviewPlayers()
            topic.setText(project.optString("topic"))
            script.setText(project.optString("script"))
            title.setText(project.optString("title"))
            description.setText(project.optString("description"))
            tags.setText(project.optString("tags"))
            musicUri = project.optString("musicUri").takeIf { it.isNotBlank() }
            scenes.clear()
            val array = project.optJSONArray("scenes") ?: JSONArray()
            for (i in 0 until array.length()) {
                val s = array.getJSONObject(i)
                scenes.add(Scene(s.optString("title"), s.optString("narration"), s.optString("visual"),
                    s.optString("clipUri").takeIf { it.isNotBlank() },
                    s.optLong("trimStartMs", 0L), s.optLong("trimEndMs", 0L)))
            }
            if (musicUri == null) prefs.edit().remove("music_uri").apply()
            else prefs.edit().putString("music_uri", musicUri).apply()
            renderScenes()
            setStatus("Project loaded.")
        }.setNegativeButton("CLOSE", null).show()
    }

    private fun confirmNewProject() {
        if (exporting) { toast("Export in progress"); return }
        AlertDialog.Builder(this).setTitle("NEW PROJECT")
            .setMessage("Clear current clips, voice, music, preview and timeline?")
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("CLEAR PROJECT") { _, _ -> newProject() }.show()
    }

    private fun newProject() {
        if (exporting) return
        releasePreviewPlayers()
        tts?.stop()
        scenes.clear()
        generatedFiles.forEach { it.delete() }
        generatedFiles.clear()
        musicUri = null
        playheadMs = 0L
        topic.text.clear(); script.text.clear(); title.text.clear(); description.text.clear(); tags.text.clear()
        prefs.edit().remove("music_uri").remove("draft_topic").remove("draft_script")
            .remove("publish_title").remove("publish_description").remove("publish_tags").apply()
        renderScenes()
        playheadLabel.text = "PLAYHEAD 00:00"
        setStatus("New blank project. Previous preview and music released.")
        toast("New project ready")
    }

    override fun onInit(result: Int) {
        if (result == TextToSpeech.SUCCESS) {
            val language = tts?.setLanguage(Locale("hi", "IN"))
            ttsReady = language != TextToSpeech.LANG_MISSING_DATA && language != TextToSpeech.LANG_NOT_SUPPORTED
            if (ttsReady) { tts?.setSpeechRate(speechRate); tts?.setPitch(speechPitch) }
            else runOnUiThread { if (::status.isInitialized) setStatus("Hindi voice unavailable. Install Hindi voice in Android TTS settings.") }
        } else ttsReady = false
    }

    override fun onDestroy() {
        releasePreviewPlayers()
        tts?.stop(); tts?.shutdown(); tts = null
        if (!exporting) outputFile?.delete()
        super.onDestroy()
    }

    private fun addVolume(parent: LinearLayout, label: String, value: Float, change: (Float) -> Unit) {
        parent.addView(text(label, 10f, white, true), full().apply { topMargin = dp(7) })
        parent.addView(SeekBar(this).apply {
            max = 100; progress = (value * 100).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { if (fromUser) change(progress / 100f) }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }, full())
    }

    private fun slider(minimum: Int, maximum: Int, value: Float, change: (Float) -> Unit) = SeekBar(this).apply {
        max = maximum - minimum
        progress = ((value * 100).toInt() - minimum).coerceIn(0, max)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { if (fromUser) change((progress + minimum) / 100f) }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun section(parent: LinearLayout, label: String) {
        parent.addView(text(label, 10f, cyan, true).apply {
            letterSpacing = .12f; setPadding(0, dp(4), 0, dp(8))
        }, full())
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(12), dp(12), dp(12))
        background = shape(panel, 16, Color.rgb(34, 68, 105))
    }

    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun full() = LinearLayout.LayoutParams(-1, -2)

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value; textSize = size; setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun field(hintText: String, lines: Int) = EditText(this).apply {
        hint = hintText; setHintTextColor(Color.rgb(105, 130, 160)); setTextColor(white)
        textSize = 13f; minLines = lines; maxLines = maxOf(lines, 7)
        setPadding(dp(11), dp(9), dp(11), dp(9))
        background = shape(Color.rgb(8, 16, 31), 10, Color.rgb(43, 84, 124))
        setSingleLine(false)
    }

    private fun button(label: String, primary: Boolean = false, action: () -> Unit): Button = Button(this).apply {
        text = label; textSize = 9f; isAllCaps = false; typeface = Typeface.DEFAULT_BOLD
        setTextColor(white)
        background = shape(if (primary) Color.rgb(15, 91, 130) else Color.rgb(25, 44, 70),
            10, if (primary) cyan else Color.rgb(54, 93, 132))
        setOnClickListener { action() }
    }

    private fun LinearLayout.addView(view: View, weight: Int, ratio: Float) {
        addView(view, LinearLayout.LayoutParams(0, dp(46), ratio).apply { marginEnd = dp(4) })
    }

    private fun shape(color: Int, radius: Int, stroke: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); setStroke(dp(1), stroke)
    }

    private fun gradient(colors: IntArray, stroke: Int) = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM, colors
    ).apply { cornerRadius = dp(12).toFloat(); setStroke(dp(1), stroke) }

    private fun formatTime(ms: Long): String {
        val seconds = (ms / 1000L).coerceAtLeast(0L)
        return "%02d:%02d".format(seconds / 60L, seconds % 60L)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun setStatus(value: String) { if (::status.isInitialized) status.text = value }
    private fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_SHORT).show()
}
