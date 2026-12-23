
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
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.ui.PlayerView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class YouTubeStudioActivity : Activity(), TextToSpeech.OnInitListener {

    private lateinit var topicInput: EditText
    private lateinit var scriptInput: EditText
    private lateinit var statusText: TextView
    private lateinit var sceneContainer: LinearLayout

    private var tts: TextToSpeech? = null
    private var ttsReady = false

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
    private var narrationVolume = 1f

    private var videoPreviewPlayer: ExoPlayer? = null
    private var narrationPreviewPlayer: ExoPlayer? = null
    private var previewPlayerView: PlayerView? = null

    private var exportTransformer: Transformer? = null
    private var exportOutputFile: File? = null
    private var exportInProgress = false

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

        originalVideoVolume = prefs.getFloat("video_volume", 0.25f)
        narrationVolume = prefs.getFloat("narration_volume", 1f)

        tts = TextToSpeech(this, this)
        buildScreen()
    }

    // ---------------------------------------------------------
    // MAIN SCREEN
    // ---------------------------------------------------------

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

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(20))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.rgb(15, 48, 82),
                    Color.rgb(8, 20, 43),
                    Color.rgb(10, 29, 54)
                )
            ).apply {
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.rgb(50, 130, 190))
            }
        }

        header.addView(TextView(this).apply {
            text = "RAHASYA UNLIMITED  •  CREATOR WORKSPACE"
            textSize = 10f
            letterSpacing = 0.12f
            setTextColor(cyan)
        })

        header.addView(TextView(this).apply {
            text = "AURIX STUDIO"
            textSize = 27f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(white)
            setPadding(0, dp(10), 0, dp(5))
        })

        header.addView(TextView(this).apply {
            text = "AI POWERED VIDEO PRODUCTION"
            textSize = 11f
            setTextColor(muted)
        })

        header.addView(TextView(this).apply {
            text = "●  STUDIO READY       •       SHORTS 9:16"
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(100, 235, 180))
            setPadding(0, dp(18), 0, 0)
        })

        page.addView(header, matchWrap().apply {
            bottomMargin = dp(22)
        })

        // PROJECT SETUP

        val projectCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = cardBackground()
        }

        projectCard.addView(sectionTitle("01  /  PROJECT SETUP"))

        projectCard.addView(TextView(this).apply {
            text = "What are we creating today?"
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(white)
            setPadding(0, dp(10), 0, dp(5))
        })

        projectCard.addView(TextView(this).apply {
            text = "Enter your video topic and let AURIX build your script."
            textSize = 12f
            setTextColor(muted)
        })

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

        projectCard.addView(topicInput, matchWrap().apply {
            topMargin = dp(16)
            bottomMargin = dp(12)
        })

        projectCard.addView(
            actionButton("✦  GENERATE AI SCRIPT") {
                val topic = topicInput.text.toString().trim()
                if (topic.isBlank()) {
                    topicInput.error = "Enter a topic first"
                } else {
                    generateWithGemini(topic)
                }
            },
            matchWrap()
        )

        page.addView(projectCard, matchWrap().apply {
            bottomMargin = dp(18)
        })

        // SCRIPT EDITOR

        addSection(page, "02  •  SCRIPT EDITOR")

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

        topicInput.setText(prefs.getString("draft_topic", "").orEmpty())
        scriptInput.setText(prefs.getString("draft_script", "").orEmpty())

        page.addView(scriptInput, matchWrap().apply {
            bottomMargin = dp(12)
        })

        val scriptRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        scriptRow.addView(
            actionButton("SAVE DRAFT") { saveDraft() },
            LinearLayout.LayoutParams(0, dp(50), 1f).apply {
                marginEnd = dp(6)
            }
        )

        scriptRow.addView(
            actionButton("LISTEN  ▶") { speakScript() },
            LinearLayout.LayoutParams(0, dp(50), 1f).apply {
                marginStart = dp(6)
            }
        )

        page.addView(scriptRow, matchWrap().apply {
            bottomMargin = dp(8)
        })

        page.addView(
            actionButton("CLEAR SCRIPT  ✕") { clearScript() },
            matchWrap().apply { bottomMargin = dp(8) }
        )

        page.addView(
            actionButton("DOWNLOAD AUDIO  ↓") { downloadAudio() },
            matchWrap().apply { bottomMargin = dp(18) }
        )

        // SCENE MANAGER

        addSection(page, "03  •  SCENE MANAGER")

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

        // AUDIO MIXER

        addSection(page, "04  •  AUDIO MIXER")

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        controls.addView(
            actionButton("▶ PLAY") {
                initializePreviewPlayers()
                startAudioMixerPreview()
            },
            LinearLayout.LayoutParams(0, dp(48), 1f)
        )

        controls.addView(
            actionButton("⏸ PAUSE") {
                videoPreviewPlayer?.pause()
                narrationPreviewPlayer?.pause()
            },
            LinearLayout.LayoutParams(0, dp(48), 1f)
        )

        controls.addView(
            actionButton("⏹ STOP") {
                videoPreviewPlayer?.stop()
                narrationPreviewPlayer?.stop()
            },
            LinearLayout.LayoutParams(0, dp(48), 1f)
        )

        page.addView(controls, matchWrap())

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
                topMargin = dp(12)
                bottomMargin = dp(12)
            }
        )

        page.addView(TextView(this).apply {
            text = "🎬 Original Video Audio"
            textSize = 14f
            setTextColor(white)
        }, matchWrap())

        page.addView(
            createVolumeSlider(originalVideoVolume) { value ->
                originalVideoVolume = value
                videoPreviewPlayer?.volume = value
                prefs.edit().putFloat("video_volume", value).apply()
            },
            matchWrap()
        )

        page.addView(TextView(this).apply {
            text = "🎙 Script Narration Volume"
            textSize = 14f
            setTextColor(white)
        }, matchWrap())

        page.addView(
            createVolumeSlider(narrationVolume) { value ->
                narrationVolume = value
                narrationPreviewPlayer?.volume = value
                prefs.edit().putFloat("narration_volume", value).apply()
            },
            matchWrap()
        )

        page.addView(
            actionButton("🎬 GENERATE FULL HD VIDEO") {
                generateFullHdVideo()
            },
            matchWrap().apply {
                topMargin = dp(16)
                bottomMargin = dp(18)
            }
        )

        // STATUS

        addSection(page, "05  •  PRODUCTION STATUS")

        statusText = TextView(this).apply {
            text = "Ready. Create a script or write your own narration."
            textSize = 12f
            setTextColor(muted)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = cardBackground()
        }

        page.addView(statusText, matchWrap().apply {
            bottomMargin = dp(12)
        })

        page.addView(TextView(this).apply {
            text = "NEXT MODULES\n\n" +
                "○ Fact research and source checking\n" +
                "○ Scene-by-scene visual matching\n" +
                "○ Automatic 9:16 video rendering\n" +
                "○ Thumbnail and YouTube metadata\n" +
                "○ Preview, approval and YouTube upload\n\n" +
                "Current build: script draft + device TTS + video export."
            textSize = 12f
            setTextColor(muted)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = cardBackground()
        }, matchWrap())
    }

    // ---------------------------------------------------------
    // GEMINI SCRIPT
    // ---------------------------------------------------------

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
                    - Write an engaging suspenseful opening.
                    - Give specific meaningful information.
                    - Never invent facts, dates or statistics.
                    - Clearly mention uncertainty.
                    - Suggest relevant visuals for each scene.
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

                val code = connection.responseCode

                val response = (
                    if (code in 200..299) connection.inputStream
                    else connection.errorStream
                )?.bufferedReader()?.use { it.readText() }.orEmpty()

                if (code !in 200..299) {
                    throw Exception("Gemini API error ($code): $response")
                }

                val result = JSONObject(response)
                    .getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")

                runOnUiThread {
                    scriptInput.setText(result.trim())
                    statusText.text =
                        "Gemini script created. Verify facts and sources before publishing."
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

    // ---------------------------------------------------------
    // DRAFT MANAGEMENT
    // ---------------------------------------------------------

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

        statusText.text = "Draft saved on this phone."

        Toast.makeText(this, "Draft saved", Toast.LENGTH_SHORT).show()
    }

    private fun clearScript() {

        AlertDialog.Builder(this)
            .setTitle("CLEAR SCRIPT?")
            .setMessage("Current topic, script and generated scenes will be cleared.")
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("CLEAR") { _, _ ->

                topicInput.text.clear()
                scriptInput.text.clear()

                scenes.clear()
                sceneEditors.clear()
                sceneContainer.removeAllViews()

                prefs.edit()
                    .remove("draft_topic")
                    .remove("draft_script")
                    .apply()

                statusText.text = "Script and current scenes cleared."
            }
            .show()
    }

    private fun startNewScript() {

        topicInput.text.clear()
        scriptInput.text.clear()

        scenes.clear()
        sceneEditors.clear()
        sceneContainer.removeAllViews()

        statusText.text = "New project started. Enter a new topic."

        Toast.makeText(this, "New project ready", Toast.LENGTH_SHORT).show()
    }

    // ---------------------------------------------------------
    // NARRATION
    // ---------------------------------------------------------

    private fun getCleanNarration(rawScript: String): String {

        val narration = StringBuilder()
        var insideVisual = false
        var insideVoiceover = false

        for (line in rawScript.lines()) {

            val s = line.trim()
            if (s.isBlank()) continue

            if (s.contains("VISUAL", true) ||
                s.contains("विजुअल", true)
            ) {
                insideVisual = true
                insideVoiceover = false
                continue
            }

            if (s.contains("VOICEOVER", true) ||
                s.contains("वॉइसओवर", true)
            ) {
                insideVisual = false
                insideVoiceover = true

                val content = s.substringAfter(":", "").trim()
                if (content.isNotBlank()) narration.appendLine(content)
                continue
            }

            if (s.startsWith("[") ||
                s.startsWith("**[") ||
                s.startsWith("NOTE:", true)
            ) {
                insideVisual = false
                insideVoiceover = false
                continue
            }

            if (insideVisual) continue

            if (insideVoiceover) {
                narration.appendLine(s)
            } else if (
                !s.startsWith("विजुअल") &&
                !s.startsWith("Visual", true)
            ) {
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
            .trim()
    }

    private fun speakScript() {

        val raw = scriptInput.text.toString().trim()

        if (raw.isBlank()) {
            Toast.makeText(this, "Write a script first", Toast.LENGTH_SHORT).show()
            return
        }

        if (!ttsReady) {
            statusText.text = "Text-to-speech is initializing."
            return
        }

        val narration = getCleanNarration(raw)

        if (narration.isBlank()) {
            Toast.makeText(this, "No narration text found", Toast.LENGTH_SHORT).show()
            return
        }

        val result = tts?.speak(
            narration,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "aurix_script_preview"
        )

        statusText.text =
            if (result == TextToSpeech.SUCCESS) "Playing Hindi narration."
            else "Voice preview could not start."
    }

    private fun downloadAudio() {

        val raw = scriptInput.text.toString().trim()

        if (raw.isBlank()) {
            Toast.makeText(this, "Write a script first", Toast.LENGTH_SHORT).show()
            return
        }

        if (!ttsReady || tts == null) {
            Toast.makeText(this, "Hindi voice is not ready", Toast.LENGTH_SHORT).show()
            return
        }

        val narration = getCleanNarration(raw)

        if (narration.isBlank()) {
            Toast.makeText(this, "No narration found", Toast.LENGTH_SHORT).show()
            return
        }

        val fileName = "AURIX_Narration_${System.currentTimeMillis()}.wav"
        val tempFile = File(cacheDir, fileName)
        val utteranceId = "aurix_download_${System.currentTimeMillis()}"

        statusText.text = "Preparing audio file..."

        tts?.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {

                override fun onStart(id: String) {}

                override fun onDone(id: String) {

                    if (id != utteranceId) return

                    try {
                        saveAudioToDownloads(tempFile, fileName)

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
                            statusText.text = "Audio save error: ${e.message}"
                        }
                    } finally {
                        tempFile.delete()
                    }
                }

                override fun onError(id: String) {
                    if (id != utteranceId) return

                    tempFile.delete()

                    runOnUiThread {
                        statusText.text = "Audio generation failed"
                    }
                }
            }
        )

        val result = tts?.synthesizeToFile(
            narration,
            Bundle(),
            tempFile,
            utteranceId
        )

        if (result != TextToSpeech.SUCCESS) {
            statusText.text = "Audio generation could not start."
        }
    }

    private fun saveAudioToDownloads(file: File, fileName: String) {

        if (!file.exists() || file.length() == 0L) {
            throw Exception("Generated audio file is empty")
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/AURIX"
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }

        val uri = contentResolver.insert(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            values
        ) ?: throw Exception("Could not create download")

        try {
            contentResolver.openOutputStream(uri)?.use { output ->
                file.inputStream().use { input ->
                    input.copyTo(output)
                }
            } ?: throw Exception("Cannot save audio")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val complete = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                contentResolver.update(uri, complete, null, null)
            }

        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            throw e
        }
    }

    // ---------------------------------------------------------
    // SCENE MANAGER
    // ---------------------------------------------------------

    private fun generateScenes() {

        val text = scriptInput.text.toString().trim()

        if (text.isEmpty()) {
            Toast.makeText(this, "Pehle script likho", Toast.LENGTH_SHORT).show()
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

            val narration = lines.joinToString("\n")

            scenes.add(
                Scene(
                    title = "Scene ${index + 1}",
                    narration = narration,
                    visual = "Create a realistic cinematic vertical 9:16 visual for: $narration"
                )
            )
        }

        renderScenes()

        statusText.text = "${scenes.size} scenes generated."
    }

    
private fun renderScenes() {

    sceneContainer.removeAllViews()
    sceneEditors.clear()

    scenes.forEachIndexed { index, scene ->

        val sceneCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = cardBackground()
        }

        // Scene heading and status
        val headingRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val heading = TextView(this).apply {
            text = "SCENE ${index + 1}"
            textSize = 16f
            setTextColor(cyan)
            typeface = Typeface.DEFAULT_BOLD
        }

        headingRow.addView(
            heading,
            LinearLayout.LayoutParams(0, dp(42), 1f)
        )

        val status = TextView(this).apply {
            text = if (!scene.clipUri.isNullOrBlank()) {
                "● VIDEO READY"
            } else {
                "● PENDING"
            }
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(
                if (!scene.clipUri.isNullOrBlank())
                    Color.rgb(100, 235, 180)
                else
                    Color.rgb(255, 190, 90)
            )
        }

        headingRow.addView(status)
        sceneCard.addView(headingRow)

        // Scene narration
        sceneCard.addView(TextView(this).apply {
            text = "🎙 NARRATION"
            textSize = 11f
            setTextColor(cyan)
            setPadding(0, dp(10), 0, dp(6))
        })

        val narration = EditText(this).apply {
            setText(scene.narration)
            hint = "Scene narration"
            setTextColor(white)
            setHintTextColor(muted)
            textSize = 13f
            setSingleLine(false)
            minLines = 3
            background = fieldBackground()
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }

        sceneCard.addView(narration, matchWrap())

        // Visual prompt
        sceneCard.addView(TextView(this).apply {
            text = "🎬 VISUAL PROMPT"
            textSize = 11f
            setTextColor(cyan)
            setPadding(0, dp(12), 0, dp(6))
        })

        val visual = EditText(this).apply {
            setText(scene.visual)
            hint = "Describe the visual for this scene"
            setTextColor(white)
            setHintTextColor(muted)
            textSize = 13f
            setSingleLine(false)
            minLines = 3
            background = fieldBackground()
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }

        sceneCard.addView(visual, matchWrap())

        sceneEditors.add(Pair(narration, visual))

        // Selected video information
        val videoInfo = TextView(this).apply {
            text = scene.clipUri?.let {
                "Selected video: ${Uri.parse(it).lastPathSegment ?: "Video attached"}"
            } ?: "No video attached to this scene"
            textSize = 11f
            setTextColor(muted)
            setPadding(0, dp(10), 0, dp(6))
        }

        sceneCard.addView(videoInfo)

        // Gallery selection
        sceneCard.addView(
            actionButton(
                if (scene.clipUri != null)
                    "CHANGE VIDEO  ↻"
                else
                    "＋ CHOOSE VIDEO"
            ) {
                pickVideoForScene(index)
            },
            matchWrap()
        )

        // Scene management buttons
        val manageRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        manageRow.addView(
            actionButton("↑ MOVE UP") {
                moveScene(index, -1)
            },
            LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                marginEnd = dp(4)
            }
        )

        manageRow.addView(
            actionButton("↓ MOVE DOWN") {
                moveScene(index, 1)
            },
            LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                marginStart = dp(4)
            }
        )

        sceneCard.addView(manageRow, matchWrap().apply {
            topMargin = dp(8)
        })

        sceneCard.addView(
            actionButton("REMOVE SCENE  ✕") {
                removeScene(index)
            },
            matchWrap().apply {
                topMargin = dp(6)
            }
        )

        sceneContainer.addView(
            sceneCard,
            matchWrap().apply {
                bottomMargin = dp(14)
            }
        )
    }
}

private fun moveScene(index: Int, direction: Int) {

    syncSceneEditors()

    val newIndex = index + direction

    if (index !in scenes.indices || newIndex !in scenes.indices) {
        return
    }

    val scene = scenes.removeAt(index)
    scenes.add(newIndex, scene)

    renderScenes()

    statusText.text = "Scene order updated."
}

private fun removeScene(index: Int) {

    if (index !in scenes.indices) return

    AlertDialog.Builder(this)
        .setTitle("REMOVE SCENE?")
        .setMessage("This scene will be removed from the current project.")
        .setNegativeButton("CANCEL", null)
        .setPositiveButton("REMOVE") { _, _ ->

            syncSceneEditors()

            scenes.removeAt(index)

            renderScenes()

            statusText.text = "Scene removed. ${scenes.size} scenes remaining."
        }
        .show()
}


    private fun syncSceneEditors() {

        scenes.forEachIndexed { index, scene ->

            val editor = sceneEditors.getOrNull(index) ?: return@forEachIndexed

            scene.narration = editor.first.text.toString().trim()
            scene.visual = editor.second.text.toString().trim()
        }
    }

    private fun saveScenes() {

        if (scenes.isEmpty()) {
            Toast.makeText(this, "Pehle Generate Scenes karo", Toast.LENGTH_SHORT).show()
            return
        }

        syncSceneEditors()

        val projects = JSONArray(prefs.getString("saved_projects", "[]"))
        val sceneArray = JSONArray()

        scenes.forEach { scene ->

            val obj = JSONObject().apply {
                put("title", scene.title)
                put("narration", scene.narration)
                put("visual", scene.visual)
                put("clipUri", scene.clipUri ?: "")
            }

            sceneArray.put(obj)
        }

        val project = JSONObject().apply {
            put("topic", topicInput.text.toString().trim())
            put("script", scriptInput.text.toString())
            put("scenes", sceneArray)
            put("savedAt", System.currentTimeMillis())
        }

        projects.put(project)

        prefs.edit()
            .putString("saved_projects", projects.toString())
            .apply()

        Toast.makeText(this, "Project saved successfully!", Toast.LENGTH_SHORT).show()
    }

    private fun loadScenes() {

        try {
            val projects = JSONArray(prefs.getString("saved_projects", "[]"))

            if (projects.length() == 0) {
                Toast.makeText(this, "No saved projects found", Toast.LENGTH_SHORT).show()
                return
            }

            val names = Array(projects.length()) { index ->

                val project = projects.getJSONObject(index)
                val topic = project.optString("topic", "").ifBlank {
                    "Untitled Project"
                }

                "Project ${index + 1} — $topic"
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

                    statusText.text = "Project opened successfully."
                }
                .setNegativeButton("CLOSE", null)
                .show()

        } catch (e: Exception) {
            Toast.makeText(this, "Load error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // ---------------------------------------------------------
    // VIDEO GALLERY
    // ---------------------------------------------------------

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

    @Deprecated("Using the existing document picker flow")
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

    // ---------------------------------------------------------
    // TTS SCENE AUDIO GENERATION
    // ---------------------------------------------------------

    private fun generateSceneAudio(
        index: Int,
        onComplete: (File?) -> Unit
    ) {

        if (!ttsReady || tts == null || index !in scenes.indices) {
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

        val file = File(
            cacheDir,
            "AURIX_Scene_${index}_${System.currentTimeMillis()}.wav"
        )

        val utteranceId = "aurix_scene_${index}_${System.currentTimeMillis()}"

        tts?.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {

                override fun onStart(id: String) {}

                override fun onDone(id: String) {
                    if (id == utteranceId) {
                        onComplete(if (file.exists() && file.length() > 0) file else null)
                    }
                }

                override fun onError(id: String) {
                    if (id == utteranceId) onComplete(null)
                }
            }
        )

        val result = tts?.synthesizeToFile(
            narration,
            Bundle(),
            file,
            utteranceId
        )

        if (result != TextToSpeech.SUCCESS) {
            onComplete(null)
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

    // ---------------------------------------------------------
    // AUDIO MIXER PREVIEW
    // ---------------------------------------------------------

    private fun initializePreviewPlayers() {

        if (videoPreviewPlayer == null) {
            videoPreviewPlayer = ExoPlayer.Builder(this).build().apply {
                volume = originalVideoVolume
            }
        }

        if (narrationPreviewPlayer == null) {
            narrationPreviewPlayer = ExoPlayer.Builder(this).build().apply {
                volume = narrationVolume
            }
        }

        previewPlayerView?.player = videoPreviewPlayer
    }

    private fun startAudioMixerPreview() {

        val videoPlayer = videoPreviewPlayer ?: return
        val narrationPlayer = narrationPreviewPlayer ?: return

        if (videoPlayer.mediaItemCount > 0 &&
            videoPlayer.playbackState != ExoPlayer.STATE_IDLE
        ) {
            videoPlayer.play()
            narrationPlayer.play()
            return
        }

        syncSceneEditors()

        val selectedScenes = scenes.filter {
            !it.clipUri.isNullOrBlank()
        }

        if (selectedScenes.isEmpty()) {
            Toast.makeText(this, "Pehle video clips select karo", Toast.LENGTH_SHORT).show()
            return
        }

        statusText.text = "Preparing audio mixer preview..."

        generateSelectedSceneAudio(selectedScenes) { audioFiles ->

            runOnUiThread {

                if (audioFiles == null ||
                    audioFiles.size != selectedScenes.size
                ) {
                    statusText.text = "Narration audio generation failed."
                    return@runOnUiThread
                }

                val videoItems = mutableListOf<MediaItem>()

                for (index in selectedScenes.indices) {

                    val videoUri = selectedScenes[index].clipUri
                        ?: return@runOnUiThread

                    val videoDuration = getVideoDurationMs(videoUri)
                    val audioDuration = getAudioDurationMs(audioFiles[index])

                    if (videoDuration <= 0L || audioDuration <= 0L) {
                        statusText.text = "Could not read video/audio duration."
                        return@runOnUiThread
                    }

                    var remaining = audioDuration

                    while (remaining > 0L) {

                        val clipDuration = minOf(videoDuration, remaining)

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

                videoPlayer.setMediaItems(videoItems)

                narrationPlayer.setMediaItems(
                    audioFiles.map {
                        MediaItem.fromUri(Uri.fromFile(it))
                    }
                )

                videoPlayer.prepare()
                narrationPlayer.prepare()

                videoPlayer.volume = originalVideoVolume
                narrationPlayer.volume = narrationVolume

                videoPlayer.play()
                narrationPlayer.play()

                statusText.text = "Audio mixer preview playing."
            }
        }
    }

    // ---------------------------------------------------------
    // MEDIA DURATION
    // ---------------------------------------------------------

    private fun getAudioDurationMs(file: File): Long {

        val retriever = MediaMetadataRetriever()

        return try {
            retriever.setDataSource(file.absolutePath)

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

    // ---------------------------------------------------------
    // MEDIA3 AUDIO EFFECTS
    // ---------------------------------------------------------

    @OptIn(UnstableApi::class)
    private fun createVolumeEffects(volume: Float): Effects {

        val safeVolume = volume.coerceIn(0f, 1f)
        val processor = ChannelMixingAudioProcessor()

        processor.putChannelMixingMatrix(
            ChannelMixingMatrix(
                1,
                1,
                floatArrayOf(safeVolume)
            )
        )

        processor.putChannelMixingMatrix(
            ChannelMixingMatrix(
                2,
                2,
                floatArrayOf(
                    safeVolume, 0f,
                    0f, safeVolume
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

        val narrationItems = audioFiles.map { file ->

            val item = MediaItem.fromUri(Uri.fromFile(file))

            EditedMediaItem.Builder(item)
                .setEffects(createVolumeEffects(narrationVolume))
                .build()
        }

        return EditedMediaItemSequence(narrationItems)
    }

    @OptIn(UnstableApi::class)
    private fun createSyncedVideoItems(
        selectedScenes: List<Scene>,
        audioFiles: List<File>
    ): List<EditedMediaItem>? {

        if (selectedScenes.size != audioFiles.size) return null

        val syncedItems = mutableListOf<EditedMediaItem>()

        for (index in selectedScenes.indices) {

            val videoUri = selectedScenes[index].clipUri ?: return null

            val videoDuration = getVideoDurationMs(videoUri)
            val audioDuration = getAudioDurationMs(audioFiles[index])

            if (videoDuration <= 0L || audioDuration <= 0L) return null

            var remaining = audioDuration

            while (remaining > 0L) {

                val clipDuration = minOf(videoDuration, remaining)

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

    @OptIn(UnstableApi::class)
    private fun createMixedComposition(
        videoItems: List<EditedMediaItem>,
        audioFiles: List<File>
    ): Composition {

        val videoSequence = EditedMediaItemSequence(videoItems)
        val narrationSequence = createNarrationSequence(audioFiles)

        return Composition.Builder(
            listOf(videoSequence, narrationSequence)
        ).build()
    }

    // ---------------------------------------------------------
    // FULL HD VIDEO EXPORT
    // ---------------------------------------------------------

    @OptIn(UnstableApi::class)
    private fun generateFullHdVideo() {

        if (exportInProgress) {
            Toast.makeText(this, "Export already in progress", Toast.LENGTH_SHORT).show()
            return
        }

        syncSceneEditors()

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

        if (!ttsReady) {
            Toast.makeText(this, "Hindi TTS is not ready", Toast.LENGTH_SHORT).show()
            return
        }

        exportInProgress = true

        val outputFile = File(
            cacheDir,
            "AURIX_Video_${System.currentTimeMillis()}.mp4"
        )

        exportOutputFile = outputFile

        statusText.text = "Generating scene narration..."

        generateSelectedSceneAudio(selectedScenes) { audioFiles ->

            runOnUiThread {

                if (audioFiles == null ||
                    audioFiles.size != selectedScenes.size
                ) {
                    finishExportFailure("Narration audio generation failed.")
                    return@runOnUiThread
                }

                statusText.text = "Synchronizing video and narration..."

                val videoItems = createSyncedVideoItems(
                    selectedScenes,
                    audioFiles
                )

                if (videoItems == null) {
                    finishExportFailure("Scene audio/video synchronization failed.")
                    return@runOnUiThread
                }

                try {

                    val composition = createMixedComposition(
                        videoItems,
                        audioFiles
                    )

                    statusText.text = "Full HD video rendering started..."

                    val listener = object : Transformer.Listener {

                        override fun onCompleted(
                            composition: Composition,
                            exportResult: ExportResult
                        ) {
                            saveExportedVideo(outputFile)
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            finishExportFailure(
                                "Video rendering failed: ${exportException.message}"
                            )
                        }
                    }

                    val transformer = Transformer.Builder(this)
                        .setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .addListener(listener)
                        .build()

                    exportTransformer = transformer

                    transformer.start(
                        composition,
                        outputFile.absolutePath
                    )

                } catch (e: Exception) {
                    finishExportFailure("Export error: ${e.message}")
                }
            }
        }
    }

    private fun saveExportedVideo(outputFile: File) {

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

            val uri = contentResolver.insert(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                values
            ) ?: throw Exception("Video save failed")

            try {

                contentResolver.openOutputStream(uri)?.use { output ->
                    outputFile.inputStream().use { input ->
                        input.copyTo(output)
                    }
                } ?: throw Exception("Cannot write video")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val complete = ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }
                    contentResolver.update(uri, complete, null, null)
                }

            } catch (e: Exception) {
                contentResolver.delete(uri, null, null)
                throw e
            }

            outputFile.delete()

            exportInProgress = false
            exportTransformer = null
            exportOutputFile = null

            statusText.text = "Video exported successfully! Movies/AURIX"

            Toast.makeText(
                this,
                "AURIX Video Ready!",
                Toast.LENGTH_LONG
            ).show()

        } catch (e: Exception) {
            finishExportFailure("Video save error: ${e.message}")
        }
    }

    private fun finishExportFailure(message: String) {

        exportInProgress = false

        exportOutputFile?.delete()
        exportOutputFile = null
        exportTransformer = null

        if (::statusText.isInitialized) {
            statusText.text = message
        }

        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    // ---------------------------------------------------------
    // TTS INITIALIZATION
    // ---------------------------------------------------------

    override fun onInit(status: Int) {

        if (status == TextToSpeech.SUCCESS) {

            val result = tts?.setLanguage(Locale("hi", "IN"))

            ttsReady =
                result != TextToSpeech.LANG_MISSING_DATA &&
                result != TextToSpeech.LANG_NOT_SUPPORTED

            if (!ttsReady) {
                runOnUiThread {
                    if (::statusText.isInitialized) {
                        statusText.text =
                            "Hindi TTS voice is not installed or supported. Install a Hindi voice in Android Text-to-Speech settings."
                    }
                }
            }

        } else {
            ttsReady = false
        }
    }

    // ---------------------------------------------------------
    // CLEANUP
    // ---------------------------------------------------------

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

        if (!exportInProgress) {
            exportOutputFile?.delete()
        }

        super.onDestroy()
    }

    // ---------------------------------------------------------
    // UI HELPERS
    // ---------------------------------------------------------

    private fun createVolumeSlider(
        initialValue: Float,
        onChanged: (Float) -> Unit
    ): SeekBar {

        return SeekBar(this).apply {
            max = 100
            progress = (initialValue * 100).toInt()

            setOnSeekBarChangeListener(
                object : SeekBar.OnSeekBarChangeListener {

                    override fun onProgressChanged(
                        seekBar: SeekBar?,
                        progress: Int,
                        fromUser: Boolean
                    ) {
                        onChanged(progress / 100f)
                    }

                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {}
                }
            )
        }
    }

    private fun addSection(parent: LinearLayout, label: String) {

        parent.addView(
            sectionTitle(label),
            matchWrap()
        )
    }

    private fun sectionTitle(label: String): TextView {

        return TextView(this).apply {
            text = label
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.1f
            setTextColor(cyan)
            setPadding(0, dp(4), 0, dp(9))
        }
    }

    private fun actionButton(
        label: String,
        action: () -> Unit
    ): Button {

        return Button(this).apply {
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

            setOnClickListener {
                action()
            }
        }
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

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
