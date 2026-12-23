package com.example.myaiassistant

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import android.app.AlertDialog
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.speech.tts.UtteranceProgressListener
import java.io.File
import android.os.ParcelFileDescriptor
import java.net.HttpURLConnection
import java.net.URL
import android.content.Intent
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Composition
import androidx.media3.transformer.Transformer
import androidx.media3.common.MimeTypes
import android.net.Uri
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ExportException
import android.widget.SeekBar
import android.media.MediaMetadataRetriever
import androidx.media3.transformer.Effects
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
/**
 * First offline-friendly AURIX YouTube Studio milestone.
 * This screen creates and saves an editable Shorts script draft and can read
 * the script using Android's installed Hindi TTS voice. It does not claim to
 * research facts, generate video footage, or upload to YouTube yet.
 */
class YouTubeStudioActivity : Activity(), TextToSpeech.OnInitListener {

    private lateinit var topicInput: EditText
    private lateinit var scriptInput: EditText
    private lateinit var statusText: TextView
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private lateinit var sceneContainer: LinearLayout

data class Scene(
    val title: String,
    var narration: String,
    var visual: String,
    var clipUri: String? = null
)

private val scenes = mutableListOf<Scene>()
private val sceneEditors = mutableListOf<Pair<EditText, EditText>>()
private var pendingSceneIndex = -1
    private var originalVideoVolume = 0.25f
private var narrationVolume = 1.0f
    private var videoPreviewPlayer: ExoPlayer? = null
private var narrationPreviewPlayer: ExoPlayer? = null
private var previewPlayerView: PlayerView? = null
private var previewAudioFiles: List<File>? = null

    private val prefs by lazy {
        getSharedPreferences("aurix_youtube_studio", MODE_PRIVATE)
    }

    private val bg = Color.rgb(4, 10, 27)
    private val card = Color.rgb(13, 25, 51)
    private val cyan = Color.rgb(80, 220, 255)
    private val white = Color.WHITE
    private val muted = Color.rgb(155, 177, 205)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = Color.BLACK
        tts = TextToSpeech(this, this)
        buildScreen()
    }

    private fun buildScreen() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
        }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(28))
        }
        scroll.addView(page)
        setContentView(scroll)

        val back = TextView(this).apply {
            text = "‹   BACK TO AURIX"
            textSize = 13f
            setTextColor(cyan)
            setPadding(0, 0, 0, dp(18))
            setOnClickListener { finish() }
        }
        page.addView(back)

        page.addView(TextView(this).apply {
            text = "AI YOUTUBE STUDIO"
            textSize = 23f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setTextColor(white)
        })
        page.addView(TextView(this).apply {
            text = "RAHASYA UNLIMITED  •  SHORTS WORKSPACE"
            textSize = 9f
            letterSpacing = 0.12f
            setTextColor(cyan)
            setPadding(0, dp(5), 0, dp(18))
        })

        addSection(page, "1  •  VIDEO TOPIC")
        topicInput = EditText(this).apply {
            hint = "Example: Haripurdhar snowfall mystery"
            setHintTextColor(Color.rgb(115, 139, 170))
            setTextColor(white)
            textSize = 14f
            setSingleLine(false)
            minLines = 2
            maxLines = 3
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = fieldBackground()
        }
        page.addView(topicInput, matchWrap().apply { bottomMargin = dp(12) })

        val generate = actionButton("GENERATE AI SCRIPT") {
    val topic = topicInput.text.toString().trim()

    if (topic.isBlank()) {
        topicInput.error = "Enter a topic first"
    } else {
        generateWithGemini(topic)
    }
        }
        page.addView(generate, matchWrap().apply { bottomMargin = dp(18) })

        addSection(page, "2  •  EDIT YOUR HINDI SCRIPT")
        val clearScriptButton = actionButton("🗑 CLEAR SCRIPT") {
    scriptInput.text.clear()
    prefs.edit().remove("draft_script").apply()
}

page.addView(
    clearScriptButton,
    matchWrap().apply { bottomMargin = dp(8) }
)
        scriptInput = EditText(this).apply {
            hint = "Your Hindi narration will appear here..."
            setHintTextColor(Color.rgb(115, 139, 170))
            setTextColor(white)
            textSize = 14f
            gravity = Gravity.TOP or Gravity.START
            minLines = 12
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = fieldBackground()
        }
        val savedScript = prefs.getString("draft_script", "").orEmpty()
        val savedTopic = prefs.getString("draft_topic", "").orEmpty()
        topicInput.setText(savedTopic)
        scriptInput.setText(savedScript)
        page.addView(scriptInput, matchWrap().apply { bottomMargin = dp(12) })

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(actionButton("SAVE DRAFT") { saveDraft() }, LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginEnd = dp(6) })
        row.addView(actionButton("LISTEN  ▶") { speakScript() }, LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginStart = dp(6) })
        page.addView(row, matchWrap().apply { bottomMargin = dp(18) })
        page.addView(
    actionButton("DOWNLOAD AUDIO  ↓") { downloadAudio() },
    matchWrap().apply { bottomMargin = dp(18) }
)
        addSection(page, "3  •  SCENE MANAGER")

sceneContainer = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
}

page.addView(
    actionButton("GENERATE SCENES") { generateScenes() },
    matchWrap()
)

page.addView(
    actionButton("SAVE SCENES") { saveScenes() },
    matchWrap()
)

page.addView(
    actionButton("LOAD SAVED SCENES") { loadScenes() },
    matchWrap()
)
page.addView(
    actionButton("＋ NEW SCRIPT") { startNewScript() },
    matchWrap()
)

page.addView(sceneContainer, matchWrap())
addSection(page, "AUDIO MIXER")
val previewControls = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = android.view.Gravity.CENTER
}

previewControls.addView(
    actionButton("▶ PLAY") {
        initializePreviewPlayers()
        startAudioMixerPreview()
    },
    LinearLayout.LayoutParams(0, dp(48), 1f)
)

previewControls.addView(
    actionButton("⏸ PAUSE") {
        videoPreviewPlayer?.pause()
        narrationPreviewPlayer?.pause()
    },
    LinearLayout.LayoutParams(0, dp(48), 1f)
)

previewControls.addView(
    actionButton("⏹ STOP") {
        videoPreviewPlayer?.stop()
        narrationPreviewPlayer?.stop()
    },
    LinearLayout.LayoutParams(0, dp(48), 1f)
)

page.addView(previewControls, matchWrap())
previewPlayerView = PlayerView(this).apply {
    useController = false
    player = null
    setBackgroundColor(Color.BLACK)
}

page.addView(
    previewPlayerView,
    LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        dp(220)
    ).apply {
        bottomMargin = dp(12)
    }
)
page.addView(TextView(this).apply {
    text = "🎬 Original Video Audio"
    textSize = 14f
    setTextColor(Color.WHITE)
}, matchWrap())

val videoVolumeSlider = SeekBar(this).apply {
    max = 100
    progress = (originalVideoVolume * 100).toInt()
    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(
            seekBar: SeekBar?,
            progress: Int,
            fromUser: Boolean
        ) {
            originalVideoVolume = progress / 100f
            videoPreviewPlayer?.volume = originalVideoVolume
        }
        override fun onStartTrackingTouch(seekBar: SeekBar?) {}
        override fun onStopTrackingTouch(seekBar: SeekBar?) {}
    })
}
page.addView(videoVolumeSlider, matchWrap())

page.addView(TextView(this).apply {
    text = "🎙 Script Narration Volume"
    textSize = 14f
    setTextColor(Color.WHITE)
}, matchWrap())

val narrationVolumeSlider = SeekBar(this).apply {
    max = 100
    progress = (narrationVolume * 100).toInt()
    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(
            seekBar: SeekBar?,
            progress: Int,
            fromUser: Boolean
        ) {
            narrationVolume = progress / 100f
            narrationPreviewPlayer?.volume = narrationVolume
        }
        override fun onStartTrackingTouch(seekBar: SeekBar?) {}
        override fun onStopTrackingTouch(seekBar: SeekBar?) {}
    })
}

page.addView(narrationVolumeSlider, matchWrap())
page.addView(
    actionButton("🎬 GENERATE FULL HD VIDEO") {
        generateFullHdVideo()
    },
    matchWrap().apply {
        topMargin = dp(16)
        bottomMargin = dp(18)
    }
)

        addSection(page, "3  •  PRODUCTION STATUS")
        statusText = TextView(this).apply {
            text = "Ready. Create a starter script or write your own narration."
            textSize = 12f
            setTextColor(muted)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = cardBackground()
        }
        page.addView(statusText, matchWrap().apply { bottomMargin = dp(12) })

        val roadmap = TextView(this).apply {
            text = "NEXT MODULES\n\n○ Fact research and source checking\n○ Scene-by-scene visual matching\n○ Automatic 9:16 video rendering\n○ Thumbnail and YouTube metadata\n○ Preview, approval and YouTube upload\n\nCurrent build: local script draft + device TTS only."
            textSize = 12f
            setTextColor(muted)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = cardBackground()
        }
        page.addView(roadmap, matchWrap())
    }

    private fun makeStarterScript(topic: String): String = """[HOOK — 0–3 sec]
क्या आप जानते हैं $topic के बारे में एक ऐसी बात, जो आपको हैरान कर सकती है?

[INTRO — 3–8 sec]
आज हम जानेंगे $topic से जुड़ी कुछ दिलचस्प बातें।

[FACT 1 — 8–20 sec]
यहाँ पहला verified fact जोड़ें। उसका भरोसेमंद source जरूर check करें।

[FACT 2 — 20–35 sec]
यहाँ दूसरा verified fact और उससे जुड़ा visual जोड़ें।

[FACT 3 — 35–48 sec]
यहाँ तीसरा verified fact या रोचक जानकारी जोड़ें।

[ENDING — 48–55 sec]
आपको इनमें से कौन-सी बात सबसे ज्यादा हैरान करने वाली लगी? Comment में बताइए और ऐसी ही videos के लिए RAHASYA UNLIMITED को subscribe करें।

NOTE: यह editable starter template है, researched/fact-checked final script नहीं।"""
    @OptIn(UnstableApi::class)
private fun initializePreviewPlayers() {
    if (videoPreviewPlayer != null &&
        narrationPreviewPlayer != null
    ) return

    videoPreviewPlayer = ExoPlayer.Builder(this).build().apply {
        volume = originalVideoVolume
    }

    narrationPreviewPlayer = ExoPlayer.Builder(this).build().apply {
        volume = narrationVolume
    }

    previewPlayerView?.player = videoPreviewPlayer
}
@OptIn(UnstableApi::class)
private fun startAudioMixerPreview() {

    val videoPlayer = videoPreviewPlayer ?: return
    val narrationPlayer = narrationPreviewPlayer ?: return

    // Paused preview ko resume karo
    if (videoPlayer.mediaItemCount > 0 &&
        videoPlayer.playbackState != ExoPlayer.STATE_IDLE
    ) {
        videoPlayer.play()
        narrationPlayer.play()
        return
    }

    val selectedScenes = scenes.filter {
        !it.clipUri.isNullOrBlank()
    }

    if (selectedScenes.isEmpty()) {
        Toast.makeText(
            this,
            "Pehle video clips select karo",
            Toast.LENGTH_SHORT
        ).show()
        return
    }

    previewAudioFiles = null

    generateSelectedSceneAudio(selectedScenes) { audioFiles ->

        runOnUiThread {

            if (audioFiles == null ||
                audioFiles.size != selectedScenes.size
            ) {
                Toast.makeText(
                    this,
                    "Narration audio generation failed",
                    Toast.LENGTH_SHORT
                ).show()
                return@runOnUiThread
            }

            val videoItems = mutableListOf<MediaItem>()

            for (index in selectedScenes.indices) {

                val videoUri = selectedScenes[index].clipUri
                    ?: return@runOnUiThread

                val videoDuration = getVideoDurationMs(videoUri)
                val audioDuration = getAudioDurationMs(audioFiles[index])

                if (videoDuration <= 0L || audioDuration <= 0L) {
                    return@runOnUiThread
                }

                var remaining = audioDuration

                while (remaining > 0L) {

                    val clipDuration = minOf(
                        videoDuration,
                        remaining
                    )

                    videoItems.add(
                        MediaItem.Builder()
                            .setUri(Uri.parse(videoUri))
                            .setClippingConfiguration(
                                MediaItem.ClippingConfiguration.Builder()
                                    .setEndPositionMs(clipDuration)
                                    .build()
                            )
                            .build()
                    )

                    remaining -= clipDuration
                }
            }

            previewAudioFiles = audioFiles

            videoPlayer.setMediaItems(videoItems)

            narrationPlayer.setMediaItems(
                audioFiles.map { file ->
                    MediaItem.fromUri(Uri.fromFile(file))
                }
            )

            videoPlayer.prepare()
            narrationPlayer.prepare()

            videoPlayer.play()
            narrationPlayer.play()
        }
    }
}
    private fun generateWithGemini(topic: String) {
    val apiKey = BuildConfig.GEMINI_API_KEY

    if (apiKey.isBlank()) {
        statusText.text = "Gemini API Key missing. Check GitHub Secrets."
        return
    }

    statusText.text = "Gemini AI is creating your Hindi script..."

    Thread {
        var connection: HttpURLConnection? = null

        try {
            val url = URL(
                
"https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent"
                )
            connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
connection.connectTimeout = 30000
connection.readTimeout = 60000
connection.doOutput = true

connection.setRequestProperty(
    "Content-Type",
    "application/json; charset=UTF-8"
)

connection.setRequestProperty("x-goog-api-key", apiKey)
            val prompt = """
                Create an original Hindi YouTube Shorts script about: $topic

                Channel: RAHASYA UNLIMITED
                Language: Natural spoken Hindi.
                Duration: 50 to 60 seconds.
                Structure:
                HOOK
                INTRO
                FACT 1
                FACT 2
                FACT 3
                ENDING

                Rules:
                - Write an engaging, suspenseful opening.
                - Give specific, meaningful information.
                - Never invent facts, dates or statistics.
                - If a fact is uncertain, clearly say so.
                - Suggest a relevant visual for each scene.
                - Do not use placeholders.
                - Do not add explanations outside the script.
            """.trimIndent()

            val body = JSONObject().apply {
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray().put(
                                JSONObject().put("text", prompt)
                            )
                        )
                    )
                )
            }

            connection.outputStream.use {
                it.write(body.toString().toByteArray(Charsets.UTF_8))
            }

            val responseCode = connection.responseCode

            val responseText = (
                if (responseCode in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }
            )?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (responseCode !in 200..299) {
                throw Exception("Gemini API error ($responseCode): $responseText")
            }

            val result = JSONObject(responseText)
                .getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")

            runOnUiThread {
                scriptInput.setText(result.trim())
                statusText.text =
                    "Gemini AI script created. Verify facts and sources before publishing."
            }

        } catch (e: Exception) {
            runOnUiThread {
                statusText.text = "Gemini error: ${e.message}"
            }
        } finally {
            connection?.disconnect()
        }
    }.start()
    }

    private fun saveDraft() {
        val topic = topicInput.text.toString().trim()
        val script = scriptInput.text.toString().trim()
        if (topic.isBlank() || script.isBlank()) {
            Toast.makeText(this, "Enter a topic and script first", Toast.LENGTH_SHORT).show()
            return
        }
        prefs.edit()
            .putString("draft_topic", topic)
            .putString("draft_script", script)
            .putLong("draft_saved_at", System.currentTimeMillis())
            .apply()
        statusText.text = "Draft saved on this phone. You can reopen it from AURIX YouTube Studio."
        Toast.makeText(this, "YouTube Shorts draft saved", Toast.LENGTH_SHORT).show()
    }

private fun getCleanNarration(rawScript: String): String {
    val lines = rawScript.lines()
    val narration = StringBuilder()
    var insideVisual = false
    var insideVoiceover = false

    for (line in lines) {
        val s = line.trim()

        if (s.isBlank()) continue

        if (s.contains("विजुअल", ignoreCase = true) ||
            s.contains("VISUAL", ignoreCase = true)) {
            insideVisual = true
            insideVoiceover = false
            continue
        }

        if (s.contains("वॉइसओवर", ignoreCase = true) ||
            s.contains("VOICEOVER", ignoreCase = true)) {
            insideVisual = false
            insideVoiceover = true

            val content = s.substringAfter(":", "").trim()
            if (content.isNotBlank()) narration.appendLine(content)
            continue
        }

        if (s.startsWith("[") ||
            s.startsWith("**[") ||
            s.startsWith("NOTE:", ignoreCase = true)) {
            insideVisual = false
            insideVoiceover = false
            continue
        }

        if (insideVisual) continue

        if (insideVoiceover) {
            narration.appendLine(s)
        } 
        else if (!s.startsWith("विजुअल") &&
         !s.startsWith("Visual")) {
    narration.appendLine(s)
        }
    }
return narration.toString()
    .replace("**", "")
    .replace("*", "")
    .replace("#", "")
    .replace("_", "")
    .replace("—", " ")
    .replace("–", " ")
    .replace("-", " ")
    .replace(":", " ")
    .replace("।", "। ")
    .trim()
}


private fun speakScript() {
    val rawScript = scriptInput.text.toString().trim()

    if (rawScript.isBlank()) {
        Toast.makeText(this, "Write or create a script first", Toast.LENGTH_SHORT).show()
        return
    }

    if (!ttsReady) {
        statusText.text = "Text-to-speech is initializing. Try again in a moment."
        return
    }

    val cleanScript = getCleanNarration(rawScript)

    if (cleanScript.isBlank()) {
        Toast.makeText(this, "No narration text found", Toast.LENGTH_SHORT).show()
        return
    }

    val result = tts?.speak(
        cleanScript,
        TextToSpeech.QUEUE_FLUSH,
        null,
        "aurix_shorts_preview"
    )

    statusText.text = if (result == TextToSpeech.SUCCESS) {
        "Playing clean Hindi narration preview."
    } else {
        "Voice preview could not start."
    }
}


private fun downloadAudio() {
    val rawScript = scriptInput.text.toString().trim()

    if (rawScript.isBlank()) {
        Toast.makeText(this, "Write a script first", Toast.LENGTH_SHORT).show()
        return
    }

    if (!ttsReady || tts == null) {
        Toast.makeText(this, "Hindi voice is not ready", Toast.LENGTH_SHORT).show()
        return
    }
val cleanScript = getCleanNarration(rawScript)

    if (cleanScript.isBlank()) {
        Toast.makeText(this, "No narration found", Toast.LENGTH_SHORT).show()
        return
    }

    val fileName = "AURIX_Narration_${System.currentTimeMillis()}.wav"
    val tempFile = File(cacheDir, fileName)
    val outputDescriptor = ParcelFileDescriptor.open(
    tempFile,
    ParcelFileDescriptor.MODE_CREATE or
    ParcelFileDescriptor.MODE_READ_WRITE or
    ParcelFileDescriptor.MODE_TRUNCATE
)
    val utteranceId = "aurix_download_audio"

    statusText.text = "Preparing audio file..."

    tts?.setOnUtteranceProgressListener(
        object : UtteranceProgressListener() {
            override fun onStart(id: String) {}

            override fun onDone(id: String) {
                try {
                    outputDescriptor.close()
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav")
                        put(
                            MediaStore.MediaColumns.RELATIVE_PATH,
                            Environment.DIRECTORY_DOWNLOADS + "/AURIX"
                        )
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }

                    val uri = contentResolver.insert(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        values
                    ) ?: throw Exception("Could not create download")

                    contentResolver.openOutputStream(uri)?.use { output ->
                        tempFile.inputStream().use { input ->
                            input.copyTo(output)
                        }
                    } ?: throw Exception("Could not save audio")

                    val complete = ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }
                    contentResolver.update(uri, complete, null, null)

                    tempFile.delete()

                    runOnUiThread {
                        statusText.text = "Audio saved in Downloads/AURIX"
                        Toast.makeText(
                            this@YouTubeStudioActivity,
                            "Audio downloaded successfully",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        statusText.text = "Audio could not be saved: ${e.message}"
                    }
                }
            }

            override fun onError(id: String) {
                tempFile.delete()
                runOnUiThread {
                    statusText.text = "Audio generation failed"
                }
            }
        }
    )

    val result = tts?.synthesizeToFile(
    cleanScript,
    Bundle(),
    outputDescriptor,
    utteranceId
)

    if (result != TextToSpeech.SUCCESS) {
        statusText.text = "Audio generation could not start"
    }
}


private fun generateScenes() {
    val text = scriptInput.text.toString().trim()

    if (text.isEmpty()) {
        Toast.makeText(this, "पहले script लिखो", Toast.LENGTH_SHORT).show()
        return
    }

    scenes.clear()

    val paragraphs = text.split("\n")
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    val chunks = paragraphs.chunked(
        (paragraphs.size / 6).coerceAtLeast(1)
    ).take(6)

    chunks.forEachIndexed { index, lines ->
        scenes.add(
            Scene(
                title = "Scene ${index + 1}",
                narration = lines.joinToString("\n"),
                visual = "Create a realistic cinematic vertical 9:16 visual for: ${lines.joinToString(" ")}"
            )
        )
    }

    renderScenes()
}
private fun renderScenes() {
    sceneContainer.removeAllViews()
    sceneEditors.clear()

    scenes.forEachIndexed { index, scene ->

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = cardBackground()
        }

        val heading = TextView(this).apply {
            text = scene.title
            textSize = 17f
            setTextColor(cyan)
            setTypeface(null, Typeface.BOLD)
        }

        val narration = EditText(this).apply {
            setText(scene.narration)
            hint = "Scene narration"
            setTextColor(white)
            setHintTextColor(muted)
            setSingleLine(false)
            minLines = 3
            background = fieldBackground()
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }

        val visual = EditText(this).apply {
            setText(scene.visual)
            hint = "Visual prompt"
            setTextColor(white)
            setHintTextColor(muted)
            setSingleLine(false)
            minLines = 3
            background = fieldBackground()
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }

        card.addView(heading, matchWrap())
        card.addView(narration, matchWrap().apply {
            topMargin = dp(10)
        })
        card.addView(
    actionButton(
        if (scene.clipUri != null)
            "VIDEO SELECTED ✓"
        else
            "CHOOSE VIDEO FROM GALLERY"
    ) {
        pickVideoForScene(index)
    },
    matchWrap().apply {
        topMargin = dp(12)
    }
)
        card.addView(visual, matchWrap().apply {
            topMargin = dp(10)
        })

        sceneEditors.add(Pair(narration, visual))

        sceneContainer.addView(card, matchWrap().apply {
            bottomMargin = dp(12)
        })
    }
}
private fun saveScenes() {
    if (scenes.isEmpty()) {
        Toast.makeText(this, "Pehle Generate Scenes karo", Toast.LENGTH_SHORT).show()
        return
    }

    val prefs = getSharedPreferences("aurix_youtube_studio", MODE_PRIVATE)
    val projects = JSONArray(prefs.getString("saved_projects", "[]"))

    val sceneArray = JSONArray()

    scenes.forEachIndexed { index, scene ->
        val editor = sceneEditors.getOrNull(index)

        if (editor != null) {
            scene.narration = editor.first.text.toString()
            scene.visual = editor.second.text.toString()
        }

        val obj = JSONObject()
        obj.put("title", scene.title)
        obj.put("narration", scene.narration)
        obj.put("visual", scene.visual)
        obj.put("clipUri", scene.clipUri ?: "")
        sceneArray.put(obj)
    }

    val project = JSONObject()
    project.put("topic", topicInput.text.toString().trim())
    project.put("script", scriptInput.text.toString())
    project.put("scenes", sceneArray)
    project.put("savedAt", System.currentTimeMillis())

    projects.put(project)

    prefs.edit()
        .putString("saved_projects", projects.toString())
        .apply()

    Toast.makeText(this, "Project saved successfully!", Toast.LENGTH_SHORT).show()
}private fun loadScenes() {
    val prefs = getSharedPreferences("aurix_youtube_studio", MODE_PRIVATE)

    val saved = prefs.getString("saved_projects", "[]")

    try {
        val projects = JSONArray(saved)

        if (projects.length() == 0) {
            Toast.makeText(this, "No saved projects found", Toast.LENGTH_SHORT).show()
            return
        }

        val names = Array(projects.length()) { i ->
            val project = projects.getJSONObject(i)
            val topic = project.optString("topic", "").ifBlank { "Untitled Project" }
            "Project ${i + 1} — $topic"
        }

        AlertDialog.Builder(this)
            .setTitle("MY SAVED PROJECTS")
            .setItems(names) { _, which ->

                val project = projects.getJSONObject(which)

                topicInput.setText(project.optString("topic"))
                scriptInput.setText(project.optString("script"))

                scenes.clear()
                sceneEditors.clear()

                val sceneArray = project.getJSONArray("scenes")

                for (i in 0 until sceneArray.length()) {
                    val obj = sceneArray.getJSONObject(i)

                    scenes.add(
                        Scene(
    title = obj.optString("title"),
    narration = obj.optString("narration"),
    visual = obj.optString("visual"),
    clipUri = obj.optString("clipUri", "")
        .takeIf { it.isNotBlank() }
)
                    )
                }

                renderScenes()

                Toast.makeText(
                    this,
                    "Project opened successfully!",
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setNegativeButton("CLOSE", null)
            .show()

    } catch (e: Exception) {
        Toast.makeText(this, "Load error: ${e.message}", Toast.LENGTH_LONG).show()
    }
}

@OptIn(UnstableApi::class)
private fun generateSceneAudio(
    index: Int,
    onComplete: (File?) -> Unit
) {
    if (!ttsReady || tts == null) {
        onComplete(null)
        return
    }

    if (index !in scenes.indices) {
        onComplete(null)
        return
    }
val narration = scenes[index].narration
    .replace(Regex("""\*\*(.*?)\*\*"""), "$1")
    .replace(Regex("""\*(.*?)\*"""), "$1")
    .replace(Regex("""(?m)^#{1,6}\s*"""), "")
    .replace(Regex("""[`_~]"""), "")
    .trim()

    if (narration.isBlank()) {
        onComplete(null)
        return
    }

    val audioFile = File(
        cacheDir,
        "AURIX_Scene_${index}_${System.currentTimeMillis()}.wav"
    )

    val utteranceId = "aurix_scene_$index"

    tts?.setOnUtteranceProgressListener(
        object : UtteranceProgressListener() {

            override fun onStart(id: String) {}

            override fun onDone(id: String) {
                onComplete(audioFile)
            }

            override fun onError(id: String) {
                onComplete(null)
            }
        }
    )

    val result = tts?.synthesizeToFile(
        narration,
        Bundle(),
        audioFile,
        utteranceId
    )

    if (result != TextToSpeech.SUCCESS) {
        onComplete(null)
    }
}
private fun generateAllSceneAudio(
    index: Int = 0,
    audioFiles: MutableList<File> = mutableListOf(),
    onComplete: (List<File>?) -> Unit
) {
    if (index >= scenes.size) {
        onComplete(audioFiles)
        return
    }

    generateSceneAudio(index) { file ->

        if (file == null) {
            onComplete(null)
            return@generateSceneAudio
        }

        audioFiles.add(file)

        generateAllSceneAudio(
            index + 1,
            audioFiles,
            onComplete
        )
    }
}

private fun generateSelectedSceneAudio(
    selectedScenes: List<Scene>,
    position: Int = 0,
    audioFiles: MutableList<File> = mutableListOf(),
    onComplete: (List<File>?) -> Unit
) {
    if (position >= selectedScenes.size) {
        onComplete(audioFiles)
        return
    }

    val sceneIndex = scenes.indexOfFirst {
        it === selectedScenes[position]
    }

    if (sceneIndex == -1) {
        onComplete(null)
        return
    }

    generateSceneAudio(sceneIndex) { file ->

        if (file == null) {
            onComplete(null)
            return@generateSceneAudio
        }

        audioFiles.add(file)

        generateSelectedSceneAudio(
            selectedScenes,
            position + 1,
            audioFiles,
            onComplete
        )
    }
}

@OptIn(UnstableApi::class)
private fun createVolumeEffects(volume: Float): Effects {
    val processor = ChannelMixingAudioProcessor()

    processor.putChannelMixingMatrix(
        ChannelMixingMatrix(
            1, 1, floatArrayOf(volume)
        )
    )

    processor.putChannelMixingMatrix(
        ChannelMixingMatrix(
            2, 2,
            floatArrayOf(
                volume, 0f,
                0f, volume
            )
        )
    )

    return Effects(
        listOf(processor),
        emptyList()
    )
}
@OptIn(UnstableApi::class)
private fun createNarrationSequence(
    audioFiles: List<File>
): EditedMediaItemSequence {

    val narrationItems = audioFiles.map { audioFile ->

        val mediaItem = MediaItem.fromUri(
            Uri.fromFile(audioFile)
        )

        EditedMediaItem.Builder(mediaItem)
    .setEffects(createVolumeEffects(narrationVolume))
    .build()
    }

    return EditedMediaItemSequence(narrationItems)
}

        

private fun getAudioDurationMs(audioFile: File): Long {

    val retriever = MediaMetadataRetriever()

    return try {
        retriever.setDataSource(audioFile.absolutePath)

        retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_DURATION
        )?.toLongOrNull() ?: 0L

    } catch (e: Exception) {
        0L
    } finally {
        retriever.release()
    }
}

private fun getVideoDurationMs(videoUri: String): Long {

    val retriever = MediaMetadataRetriever()

    return try {
        retriever.setDataSource(this, Uri.parse(videoUri))

        retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_DURATION
        )?.toLongOrNull() ?: 0L

    } catch (e: Exception) {
        0L
    } finally {
        retriever.release()
    }
}


private fun createSyncedVideoItems(
    selectedScenes: List<Scene>,
    audioFiles: List<File>
): List<EditedMediaItem>? {

    if (selectedScenes.size != audioFiles.size) {
        return null
    }

    val syncedItems = mutableListOf<EditedMediaItem>()

    for (index in selectedScenes.indices) {

        val scene = selectedScenes[index]
        val videoUri = scene.clipUri ?: return null

        val videoDuration = getVideoDurationMs(videoUri)
        val audioDuration = getAudioDurationMs(audioFiles[index])

        if (videoDuration <= 0L || audioDuration <= 0L) {
            return null
        }

        var remaining = audioDuration

        while (remaining > 0L) {

            val clipDuration = minOf(
                videoDuration,
                remaining
            )

            val mediaItem = MediaItem.Builder()
                .setUri(Uri.parse(videoUri))
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setEndPositionMs(clipDuration)
                        .build()
                )
                .build()

            syncedItems.add(
                EditedMediaItem.Builder(mediaItem)
    .setRemoveAudio(false)
    .setEffects(createVolumeEffects(originalVideoVolume))
    .build()
            )

            remaining -= clipDuration
        }
    }

    return syncedItems
}

private fun prepareMixedComposition(
    selectedScenes: List<Scene>,
    onReady: (Composition?, List<File>?) -> Unit
) {
    generateSelectedSceneAudio(selectedScenes) { audioFiles ->

        if (audioFiles == null) {
            runOnUiThread {
                statusText.text =
                    "Narration audio generation failed."
                onReady(null, null)
            }
            return@generateSelectedSceneAudio
        }

        val videoItems = createSyncedVideoItems(
            selectedScenes,
            audioFiles
        )

        if (videoItems == null) {
            runOnUiThread {
                statusText.text =
                    "Scene audio/video sync failed."
                onReady(null, audioFiles)
            }
            return@generateSelectedSceneAudio
        }

        val composition = createMixedComposition(
            videoItems,
            audioFiles
        )

        runOnUiThread {
            onReady(composition, audioFiles)
        }
    }
}

private fun createMixedComposition(
    videoItems: List<EditedMediaItem>,
    audioFiles: List<File>
): Composition {

    val videoSequence =
        EditedMediaItemSequence(videoItems)

    val narrationSequence =
        createNarrationSequence(audioFiles)

    return Composition.Builder(
        listOf(videoSequence, narrationSequence)
    ).build()
}


@OptIn(UnstableApi::class)
private fun generateFullHdVideo() {

    val selectedScenes = scenes.filter {
        !it.clipUri.isNullOrBlank()
    }

    if (selectedScenes.isEmpty()) {
        Toast.makeText(
            this,
            "Pehle Gallery se video select karo",
            Toast.LENGTH_LONG
        ).show()
        return
    }

    if (selectedScenes.any { it.narration.isBlank() }) {
        Toast.makeText(
            this,
            "Har selected scene mein narration honi chahiye",
            Toast.LENGTH_LONG
        ).show()
        return
    }

    val outputFile = File(
        cacheDir,
        "AURIX_Video_${System.currentTimeMillis()}.mp4"
    )

    statusText.text = "Preparing scene audio and video..."

    try {
        val transformer = Transformer.Builder(this)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {

                override fun onCompleted(
                    composition: Composition,
                    exportResult: ExportResult
                ) {
                    try {
                        if (!outputFile.exists() || outputFile.length() == 0L) {
                            throw Exception("Exported video is empty")
                        }

                        val values = ContentValues().apply {
                            put(
                                MediaStore.MediaColumns.DISPLAY_NAME,
                                outputFile.name
                            )
                            put(
                                MediaStore.MediaColumns.MIME_TYPE,
                                "video/mp4"
                            )

                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                put(
                                    MediaStore.MediaColumns.RELATIVE_PATH,
                                    Environment.DIRECTORY_MOVIES + "/AURIX"
                                )
                                put(MediaStore.MediaColumns.IS_PENDING, 1)
                            }
                        }

                        val collection =
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                MediaStore.Video.Media.getContentUri(
                                    MediaStore.VOLUME_EXTERNAL_PRIMARY
                                )
                            } else {
                                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                            }

                        val uri = contentResolver.insert(
                            collection,
                            values
                        ) ?: throw Exception("Could not create video file")

                        contentResolver.openOutputStream(uri)?.use { output ->
                            outputFile.inputStream().use { input ->
                                input.copyTo(output)
                            }
                        } ?: throw Exception("Could not write exported video")

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val complete = ContentValues().apply {
                                put(MediaStore.MediaColumns.IS_PENDING, 0)
                            }
                            contentResolver.update(uri, complete, null, null)
                        }

                        outputFile.delete()

                        statusText.text =
                            "Video exported successfully! Movies/AURIX"

                        Toast.makeText(
                            this@YouTubeStudioActivity,
                            "AURIX Video Ready!",
                            Toast.LENGTH_LONG
                        ).show()

                    } catch (e: Exception) {
                        statusText.text =
                            "Video save error: ${e.message}"
                    }
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    outputFile.delete()
                    statusText.text =
                        "Video rendering failed: ${exportException.message}"

                    Toast.makeText(
                        this@YouTubeStudioActivity,
                        "Video export failed",
                        Toast.LENGTH_LONG
                    ).show()
                }
            })
            .build()

        statusText.text = "Generating narration and synchronizing scenes..."

        prepareMixedComposition(selectedScenes) { mixedComposition, audioFiles ->

            if (mixedComposition == null) {
                outputFile.delete()
                statusText.text =
                    "Audio/video preparation failed. Check scene clips and narration."
                return@prepareMixedComposition
            }

            try {
                statusText.text = "Rendering final video..."

                transformer.start(
                    mixedComposition,
                    outputFile.absolutePath
                )

            } catch (e: Exception) {
                outputFile.delete()
                statusText.text = "Export start error: ${e.message}"
            }
        }

    } catch (e: Exception) {
        outputFile.delete()
        statusText.text = "Export error: ${e.message}"
    }
}


private fun startNewScript() {
    topicInput.text.clear()
    scriptInput.text.clear()
    scenes.clear()
    sceneEditors.clear()
    sceneContainer.removeAllViews()

    statusText.text = "New project started. Enter a new topic."

    Toast.makeText(this, "New project ready!", Toast.LENGTH_SHORT).show()
}
    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("hi", "IN"))
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
            if (!ttsReady) runOnUiThread {
                if (::statusText.isInitialized) statusText.text = "Hindi TTS voice is not installed/supported on this phone. Install a Hindi voice in Android Text-to-Speech settings."
            }
        }
    }

    override fun onDestroy() {
    videoPreviewPlayer?.release()
    videoPreviewPlayer = null

    narrationPreviewPlayer?.release()
    narrationPreviewPlayer = null

    previewPlayerView?.player = null
    previewPlayerView = null

    tts?.stop()
    tts?.shutdown()
    tts = null

    super.onDestroy()
    }

    private fun addSection(parent: LinearLayout, label: String) {
        parent.addView(TextView(this).apply {
            text = label
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.1f
            setTextColor(cyan)
            setPadding(0, dp(4), 0, dp(9))
        }, matchWrap())
    }
    private fun pickVideoForScene(index: Int) {
    pendingSceneIndex = index

    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "video/*"
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
    }

    startActivityForResult(intent, 2101)
}

override fun onActivityResult(
    requestCode: Int,
    resultCode: Int,
    data: Intent?
) {
    super.onActivityResult(requestCode, resultCode, data)

    if (requestCode == 2101 &&
        resultCode == RESULT_OK &&
        data?.data != null
    ) {
        val uri = data.data!!

        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )

            if (pendingSceneIndex in scenes.indices) {
                scenes[pendingSceneIndex].clipUri = uri.toString()

                renderScenes()

                statusText.text =
                    "Video selected for Scene ${pendingSceneIndex + 1}"
            }
        } catch (e: Exception) {
            statusText.text = "Video selection error: ${e.message}"
        }
    }

    pendingSceneIndex = -1
}

    private fun actionButton(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 10f
        isAllCaps = false
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(white)
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(Color.rgb(18, 65, 105))
            setStroke(dp(1), Color.rgb(55, 160, 220))
        }
        setOnClickListener { action() }
    }

    private fun fieldBackground() = GradientDrawable().apply {
        cornerRadius = dp(12).toFloat()
        setColor(card)
        setStroke(dp(1), Color.rgb(43, 86, 130))
    }

    private fun cardBackground() = GradientDrawable().apply {
        cornerRadius = dp(12).toFloat()
        setColor(card)
        setStroke(dp(1), Color.rgb(35, 70, 110))
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
