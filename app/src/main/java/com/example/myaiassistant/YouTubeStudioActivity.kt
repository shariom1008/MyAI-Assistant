package com.example.myaiassistant

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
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
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.HorizontalScrollView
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
import kotlin.math.ceil

@OptIn(UnstableApi::class)
class YouTubeStudioActivity : Activity(), TextToSpeech.OnInitListener {

    private lateinit var topicInput: EditText
    private lateinit var scriptInput: EditText
    private lateinit var statusText: TextView
    private lateinit var sceneContainer: LinearLayout
    private lateinit var titleInput: EditText
    private lateinit var descriptionInput: EditText
    private lateinit var tagsInput: EditText
    private lateinit var thumbnailPromptInput: EditText

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    data class Scene(
        var title: String,
        var narration: String,
        var visual: String,
        var clipUri: String? = null,
        var audioFilePath: String? = null
    )

    private val scenes = mutableListOf<Scene>()
    private val sceneEditors = mutableListOf<Pair<EditText, EditText>>()
    private var pendingSceneIndex = -1

    private var originalVideoVolume = 0.25f
    private var narrationVolume = 1f
    private var speechRate = 1f
    private var speechPitch = 1f

    private var videoPreviewPlayer: ExoPlayer? = null
    private var narrationPreviewPlayer: ExoPlayer? = null
    private var previewPlayerView: PlayerView? = null
    private var scenePreviewPlayer: ExoPlayer? = null
    private var musicPreviewPlayer: ExoPlayer? = null
    private var musicUri: String? = null
    private var musicVolume = 0.35f
    private lateinit var musicTrackLabel: TextView
    private lateinit var timelineContainer: LinearLayout

    private var exportTransformer: Transformer? = null
    private var exportOutputFile: File? = null
    private var exportInProgress = false
    private var currentExportAudioFiles = mutableListOf<File>()

    private val prefs by lazy { getSharedPreferences("aurix_youtube_studio", MODE_PRIVATE) }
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
        speechRate = prefs.getFloat("speech_rate", 1f)
        speechPitch = prefs.getFloat("speech_pitch", 1f)
        musicVolume = prefs.getFloat("music_volume", 0.35f)
        musicUri = prefs.getString("music_uri", null)
        tts = TextToSpeech(this, this)
        buildScreen()
        restoreDraft()
    }

    private fun buildScreen() {
        val scroll = ScrollView(this).apply { setBackgroundColor(bg); isFillViewport = true }
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(24), dp(18), dp(30)) }
        scroll.addView(page)
        setContentView(scroll)

        page.addView(TextView(this).apply {
            text = "‹   BACK TO AURIX"; textSize = 13f; setTextColor(cyan); setPadding(0, 0, 0, dp(18))
            setOnClickListener { finish() }
        })
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(20), dp(18), dp(20))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(15, 48, 82), Color.rgb(8, 20, 43), Color.rgb(10, 29, 54))).apply {
                cornerRadius = dp(18).toFloat(); setStroke(dp(1), Color.rgb(50, 130, 190))
            }
        }
        header.addView(label("RAHASYA UNLIMITED  •  CREATOR WORKSPACE", 10f, cyan, true))
        header.addView(TextView(this).apply { text = "AURIX STUDIO PRO"; textSize = 27f; typeface = Typeface.DEFAULT_BOLD; setTextColor(white); setPadding(0, dp(10), 0, dp(5)) })
        header.addView(label("AI SCRIPT • SCENE PRODUCTION • AUDIO • VIDEO EXPORT", 11f, muted))
        header.addView(label("●  STUDIO READY       •       SHORTS 9:16", 10f, Color.rgb(100, 235, 180), true).apply { setPadding(0, dp(16), 0, 0) })
        page.addView(header, matchWrap().apply { bottomMargin = dp(20) })

        addSection(page, "01  /  PROJECT SETUP")
        val projectCard = cardColumn()
        projectCard.addView(label("What are we creating today?", 18f, white, true))
        projectCard.addView(label("Topic, format and creative direction", 12f, muted))
        topicInput = editField("Example: Haripurdhar snowfall mystery", 2)
        projectCard.addView(topicInput, matchWrap().apply { topMargin = dp(12); bottomMargin = dp(10) })
        projectCard.addView(actionButton("✦ GENERATE AI SCRIPT") { val t = topicInput.text.toString().trim(); if (t.isBlank()) topicInput.error = "Enter topic" else generateWithGemini(t) }, matchWrap())
        val quick = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        quick.addView(actionButton("NEW PROJECT") { startNewScript() }, weightParams())
        quick.addView(actionButton("SAVE DRAFT") { saveDraft() }, weightParams())
        projectCard.addView(quick, matchWrap().apply { topMargin = dp(7) })
        page.addView(projectCard, matchWrap().apply { bottomMargin = dp(18) })

        addSection(page, "02  /  SCRIPT WORKSPACE")
        scriptInput = editField("Your Hindi narration will appear here...", 12).apply { gravity = Gravity.TOP or Gravity.START }
        page.addView(scriptInput, matchWrap().apply { bottomMargin = dp(8) })
        val scriptTools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        scriptTools.addView(actionButton("LISTEN ▶") { speakScript() }, weightParams())
        scriptTools.addView(actionButton("DOWNLOAD AUDIO ↓") { downloadAudio() }, weightParams())
        page.addView(scriptTools, matchWrap())
        val rewriteTools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        rewriteTools.addView(actionButton("IMPROVE HOOK") { transformScript("Rewrite only the opening hook to be more gripping, curiosity-driven and natural Hindi. Keep facts unchanged.") }, weightParams())
        rewriteTools.addView(actionButton("POLISH SCRIPT") { transformScript("Polish this Hindi YouTube Shorts narration for spoken delivery, pacing and clarity. Preserve all facts and uncertainty.") }, weightParams())
        page.addView(rewriteTools, matchWrap().apply { topMargin = dp(6) })
        page.addView(actionButton("SHORTEN TO 50–60 SECONDS") { transformScript("Shorten this narration to approximately 50–60 seconds of natural Hindi speech. Preserve the most important verified facts.") }, matchWrap().apply { topMargin = dp(6) })
        page.addView(actionButton("CLEAR SCRIPT  ✕") { clearScript() }, matchWrap().apply { topMargin = dp(6); bottomMargin = dp(18) })

        addSection(page, "03  /  SCENE PRODUCTION MANAGER")
        val sceneTools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        sceneTools.addView(actionButton("GENERATE SCENES") { generateScenes() }, weightParams())
        sceneTools.addView(actionButton("＋ ADD SCENE") { addScene() }, weightParams())
        page.addView(sceneTools, matchWrap())
        val saveLoad = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        saveLoad.addView(actionButton("SAVE PROJECT") { saveScenes() }, weightParams())
        saveLoad.addView(actionButton("LOAD PROJECT") { loadScenes() }, weightParams())
        page.addView(saveLoad, matchWrap().apply { topMargin = dp(6); bottomMargin = dp(10) })
        sceneContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(sceneContainer, matchWrap())

        addSection(page, "04  /  MULTI-TRACK TIMELINE")
        val timelineCard = cardColumn()
        timelineCard.addView(label("EDITING TIMELINE", 14f, white, true))
        timelineCard.addView(label("Video • Voice • Music • Scene order", 11f, muted).apply { setPadding(0, dp(3), 0, dp(8)) })
        previewPlayerView = PlayerView(this).apply { useController = true; player = null; setBackgroundColor(Color.BLACK) }
        timelineCard.addView(previewPlayerView, LinearLayout.LayoutParams(-1, dp(190)).apply { bottomMargin = dp(6) })
        val timelineTransport = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        timelineTransport.addView(actionButton("▶ PLAY") { startAudioMixerPreview() }, weightParams())
        timelineTransport.addView(actionButton("Ⅱ PAUSE") { videoPreviewPlayer?.pause(); narrationPreviewPlayer?.pause(); musicPreviewPlayer?.pause() }, weightParams())
        timelineTransport.addView(actionButton("■ STOP") { stopMixer() }, weightParams())
        timelineCard.addView(timelineTransport, matchWrap().apply { bottomMargin = dp(8) })
        timelineContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        timelineCard.addView(timelineContainer, matchWrap())
        val musicTools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        musicTools.addView(actionButton("＋ ADD MUSIC") { pickMusic() }, weightParams())
        musicTools.addView(actionButton("REMOVE MUSIC") { musicUri = null; prefs.edit().remove("music_uri").apply(); renderTimeline(); toast("Music track removed") }, weightParams())
        timelineCard.addView(musicTools, matchWrap().apply { topMargin = dp(8) })
        musicTrackLabel = label("No background music selected", 11f, muted).apply { setPadding(0, dp(6), 0, 0) }
        timelineCard.addView(musicTrackLabel, matchWrap())
        timelineCard.addView(label("Music volume", 12f, white).apply { setPadding(0, dp(8), 0, 0) })
        timelineCard.addView(volumeSlider(musicVolume) { v -> musicVolume = v; musicPreviewPlayer?.volume = v; prefs.edit().putFloat("music_volume", v).apply() }, matchWrap())
        page.addView(timelineCard, matchWrap().apply { bottomMargin = dp(16) })
        renderTimeline()

        addSection(page, "05  /  AUDIO STUDIO & MIXER")
        page.addView(label("Original video audio", 13f, white))
        page.addView(volumeSlider(originalVideoVolume) { v -> originalVideoVolume = v; videoPreviewPlayer?.volume = v; prefs.edit().putFloat("video_volume", v).apply() }, matchWrap())
        page.addView(label("Narration volume", 13f, white))
        page.addView(volumeSlider(narrationVolume) { v -> narrationVolume = v; narrationPreviewPlayer?.volume = v; prefs.edit().putFloat("narration_volume", v).apply() }, matchWrap())
        page.addView(label("Voice speed", 13f, white))
        page.addView(valueSlider(speechRate, 50, 150) { v -> speechRate = v; tts?.setSpeechRate(v); prefs.edit().putFloat("speech_rate", v).apply() }, matchWrap())
        page.addView(label("Voice pitch", 13f, white))
        page.addView(valueSlider(speechPitch, 50, 150) { v -> speechPitch = v; tts?.setPitch(v); prefs.edit().putFloat("speech_pitch", v).apply() }, matchWrap())
        page.addView(actionButton("GENERATE SELECTED SCENE AUDIO") { generateAllSceneAudio() }, matchWrap().apply { topMargin = dp(8) })

        addSection(page, "06  /  VIDEO EXPORT STUDIO")
        page.addView(label("Exports a mixed video using selected scene clips and generated narration. Output size follows the source video; use 1080p source clips for a true Full HD result.", 11f, muted))
        page.addView(actionButton("🎬 EXPORT VIDEO") { generateFullHdVideo() }, matchWrap().apply { topMargin = dp(8) })
        page.addView(actionButton("CANCEL EXPORT") { cancelExport() }, matchWrap().apply { topMargin = dp(6); bottomMargin = dp(18) })

        addSection(page, "07  /  YOUTUBE PUBLISH CENTER")
        titleInput = editField("Video title", 2)
        descriptionInput = editField("Description", 5)
        tagsInput = editField("Tags separated by commas", 3)
        thumbnailPromptInput = editField("Thumbnail concept / AI image prompt", 3)
        page.addView(label("TITLE", 10f, cyan, true)); page.addView(titleInput, matchWrap())
        page.addView(label("DESCRIPTION", 10f, cyan, true).apply { setPadding(0, dp(8), 0, dp(4)) }); page.addView(descriptionInput, matchWrap())
        page.addView(label("TAGS", 10f, cyan, true).apply { setPadding(0, dp(8), 0, dp(4)) }); page.addView(tagsInput, matchWrap())
        page.addView(label("THUMBNAIL PROMPT", 10f, cyan, true).apply { setPadding(0, dp(8), 0, dp(4)) }); page.addView(thumbnailPromptInput, matchWrap())
        val publishTools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        publishTools.addView(actionButton("COPY TITLE") { copyText(titleInput.text.toString(), "Title") }, weightParams())
        publishTools.addView(actionButton("COPY DESCRIPTION") { copyText(descriptionInput.text.toString(), "Description") }, weightParams())
        page.addView(publishTools, matchWrap().apply { topMargin = dp(6) })
        page.addView(actionButton("COPY TAGS") { copyText(tagsInput.text.toString(), "Tags") }, matchWrap().apply { topMargin = dp(6) })
        page.addView(actionButton("SAVE PUBLISH DETAILS") { savePublishDetails() }, matchWrap().apply { topMargin = dp(6) })

        addSection(page, "08  /  PRODUCTION STATUS")
        statusText = TextView(this).apply { text = "Ready. Create a script or write your own narration."; textSize = 12f; setTextColor(muted); setPadding(dp(14), dp(14), dp(14), dp(14)); background = cardBackground() }
        page.addView(statusText, matchWrap().apply { bottomMargin = dp(12) })
        page.addView(label("AI research, source verification, image/video generation and direct YouTube upload require their own API/OAuth integrations. This workspace does not claim those external actions are active until configured.", 11f, muted))
    }

    private fun restoreDraft() {
        topicInput.setText(prefs.getString("draft_topic", ""))
        scriptInput.setText(prefs.getString("draft_script", ""))
        titleInput.setText(prefs.getString("publish_title", ""))
        descriptionInput.setText(prefs.getString("publish_description", ""))
        tagsInput.setText(prefs.getString("publish_tags", ""))
        thumbnailPromptInput.setText(prefs.getString("thumbnail_prompt", ""))
    }

    private fun generateWithGemini(topic: String) {
        val prompt = """Create an original Hindi YouTube Shorts script about: $topic
Channel: RAHASYA UNLIMITED. Duration 50–60 seconds. Use HOOK, INTRO, FACT 1, FACT 2, FACT 3, ENDING.
Natural spoken Hindi, strong curiosity hook, meaningful details, no invented dates/statistics. Clearly mark uncertainty. Add concise VISUAL prompts for scenes. Do not add explanations outside the script."""
        callGemini(prompt, "Gemini is creating your Hindi script...") { result ->
            scriptInput.setText(result)
            autoSaveDraft()
            statusText.text = "AI script created. Verify facts and sources before publishing."
        }
    }

    private fun transformScript(instruction: String) {
        val current = scriptInput.text.toString().trim()
        if (current.isBlank()) { toast("Write or generate a script first"); return }
        callGemini("$instruction\n\nSCRIPT:\n$current", "AI is editing your script...") { result ->
            scriptInput.setText(result); autoSaveDraft(); statusText.text = "Script updated by AI. Review before use."
        }
    }

    private fun callGemini(prompt: String, loading: String, onSuccess: (String) -> Unit) {
        val key = BuildConfig.GEMINI_API_KEY
        if (key.isBlank()) { statusText.text = "Gemini API Key missing. Check GitHub Secrets."; return }
        statusText.text = loading
        Thread {
            var lastError = "Unknown Gemini error"
            var attempt = 0
            while (attempt < 2) {
                var conn: HttpURLConnection? = null
                try {
                    conn = (URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 45000
                        readTimeout = 150000
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                        setRequestProperty("x-goog-api-key", key)
                    }
                    val body = JSONObject()
                        .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
                        .put("generationConfig", JSONObject().put("temperature", 0.75).put("maxOutputTokens", 4096))
                    conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    val code = conn.responseCode
                    val response = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    if (code !in 200..299) {
                        val detail = try { JSONObject(response).optJSONObject("error")?.optString("message") } catch (_: Exception) { null }
                        lastError = "Gemini API $code: ${detail?.takeIf { !it.isNullOrBlank() } ?: response.take(500)}"
                        if (code == 429 || code in 500..599) throw java.io.IOException(lastError)
                        throw IllegalStateException(lastError)
                    }
                    val root = JSONObject(response)
                    val candidates = root.optJSONArray("candidates") ?: throw Exception("Gemini returned no candidates. Check API quota and key permissions.")
                    val parts = candidates.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                        ?: throw Exception("Gemini returned an empty response.")
                    val result = buildString { for (i in 0 until parts.length()) append(parts.optJSONObject(i)?.optString("text").orEmpty()) }.trim()
                    if (result.isBlank()) throw Exception("Gemini response was empty. Try again.")
                    runOnUiThread { onSuccess(result) }
                    return@Thread
                } catch (e: Exception) {
                    lastError = when (e) {
                        is java.net.SocketTimeoutException -> "Request timed out. Check internet and retry."
                        is java.net.UnknownHostException -> "No internet connection."
                        else -> e.message ?: "Gemini request failed"
                    }
                    attempt++
                    if (attempt < 2 && (e is java.io.IOException || e is java.net.SocketTimeoutException)) {
                        try { Thread.sleep(1200) } catch (_: InterruptedException) { }
                    } else break
                } finally { conn?.disconnect() }
            }
            runOnUiThread { statusText.text = "Gemini failed: $lastError"; toast("AI request failed. See status for details.") }
        }.start()
    }

    private fun saveDraft() {
        if (topicInput.text.isBlank() || scriptInput.text.isBlank()) { toast("Enter topic and script first"); return }
        autoSaveDraft(); statusText.text = "Draft saved on this phone."; toast("Draft saved")
    }

    private fun autoSaveDraft() {
        prefs.edit().putString("draft_topic", topicInput.text.toString()).putString("draft_script", scriptInput.text.toString()).putLong("draft_saved_at", System.currentTimeMillis()).apply()
    }

    private fun clearScript() {
        AlertDialog.Builder(this).setTitle("CLEAR CURRENT PROJECT?").setMessage("Current topic, script and scenes will be cleared. Saved projects remain safe.")
            .setNegativeButton("CANCEL", null).setPositiveButton("CLEAR") { _, _ ->
                topicInput.text.clear(); scriptInput.text.clear(); scenes.clear(); sceneEditors.clear(); sceneContainer.removeAllViews(); renderTimeline()
                prefs.edit().remove("draft_topic").remove("draft_script").apply(); statusText.text = "Current script and scenes cleared."
            }.show()
    }

    private fun startNewScript() {
        if (exportInProgress) { toast("Wait until export finishes"); return }
        topicInput.text.clear(); scriptInput.text.clear(); scenes.clear(); sceneEditors.clear(); sceneContainer.removeAllViews(); renderTimeline()
        titleInput.text.clear(); descriptionInput.text.clear(); tagsInput.text.clear(); thumbnailPromptInput.text.clear()
        stopMixer(); statusText.text = "New project started."; toast("New project ready")
    }

    private fun getCleanNarration(raw: String): String {
        val out = StringBuilder(); var visual = false; var voice = false
        raw.lines().forEach { line ->
            val s = line.trim(); if (s.isBlank()) return@forEach
            if (s.contains("VISUAL", true) || s.contains("विजुअल", true)) { visual = true; voice = false; return@forEach }
            if (s.contains("VOICEOVER", true) || s.contains("वॉइसओवर", true) || s.contains("NARRATION", true)) {
                visual = false; voice = true; s.substringAfter(":", "").trim().takeIf { it.isNotBlank() }?.let { out.appendLine(it) }; return@forEach
            }
            if (s.startsWith("[") || s.startsWith("NOTE:", true)) { visual = false; voice = false; return@forEach }
            if (!visual && (voice || (!s.startsWith("Visual", true) && !s.startsWith("विजुअल")))) out.appendLine(s)
        }
        return out.toString().replace("**", "").replace("*", "").replace("#", "").replace("_", "").replace("—", " ").replace("–", " ").trim()
    }

    private fun speakScript() {
        val text = getCleanNarration(scriptInput.text.toString())
        if (text.isBlank()) { toast("No narration found"); return }
        if (!ttsReady) { statusText.text = "Hindi Text-to-Speech is initializing or unavailable."; return }
        tts?.setSpeechRate(speechRate); tts?.setPitch(speechPitch)
        val result = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "aurix_script_preview")
        statusText.text = if (result == TextToSpeech.SUCCESS) "Playing narration." else "Voice preview failed."
    }

    private fun downloadAudio() {
        val text = getCleanNarration(scriptInput.text.toString())
        if (text.isBlank() || !ttsReady) { toast("Script narration / Hindi TTS not ready"); return }
        val name = "AURIX_Narration_${System.currentTimeMillis()}.wav"; val file = File(cacheDir, name); val id = "download_${System.currentTimeMillis()}"
        tts?.setSpeechRate(speechRate); tts?.setPitch(speechPitch)
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {}
            override fun onDone(utteranceId: String) { if (utteranceId != id) return; try { saveAudioToDownloads(file, name); runOnUiThread { statusText.text = "Audio saved in Downloads/AURIX"; toast("Audio downloaded") } } catch (e: Exception) { runOnUiThread { statusText.text = "Audio save error: ${e.message}" } } finally { file.delete() } }
            override fun onError(utteranceId: String) { if (utteranceId == id) runOnUiThread { statusText.text = "Audio generation failed" } }
        })
        if (tts?.synthesizeToFile(text, Bundle(), file, id) != TextToSpeech.SUCCESS) statusText.text = "Audio generation could not start."
        else statusText.text = "Generating narration audio..."
    }

    private fun saveAudioToDownloads(file: File, fileName: String) {
        if (!file.exists() || file.length() == 0L) throw Exception("Generated audio is empty")
        val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, fileName); put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav"); if (Build.VERSION.SDK_INT >= 29) { put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/AURIX"); put(MediaStore.MediaColumns.IS_PENDING, 1) } }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw Exception("Could not create download")
        try { contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } ?: throw Exception("Cannot save audio"); if (Build.VERSION.SDK_INT >= 29) contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) }
        catch (e: Exception) { contentResolver.delete(uri, null, null); throw e }
    }

    private fun generateScenes() {
        val text = scriptInput.text.toString().trim(); if (text.isBlank()) { toast("Pehle script likho"); return }
        val paragraphs = text.lines().map { it.trim() }.filter { it.isNotBlank() }
        val chunkSize = ceil(paragraphs.size / 6.0).toInt().coerceAtLeast(1)
        val chunks = paragraphs.chunked(chunkSize)
        scenes.clear()
        chunks.forEachIndexed { i, lines ->
            val narration = lines.joinToString("\n")
            scenes.add(Scene("Scene ${i + 1}", narration, "Cinematic realistic vertical 9:16 footage illustrating: $narration. Natural lighting, documentary style, no text, no watermark."))
        }
        renderScenes(); statusText.text = "${scenes.size} scenes generated. All script paragraphs retained."
    }

    private fun addScene() {
        syncSceneEditors(); val n = scenes.size + 1
        scenes.add(Scene("Scene $n", "", "Create a cinematic vertical 9:16 visual for this scene."))
        renderScenes(); statusText.text = "Scene added."
    }

    private fun renderScenes() {
        sceneContainer.removeAllViews()
        scenes.forEachIndexed { index, scene ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(8), dp(8), dp(8))
                background = cardBackground()
            }
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            info.addView(label("${index + 1}. ${scene.title}", 13f, white, true))
            info.addView(label(if (scene.clipUri.isNullOrBlank()) "VIDEO NOT ADDED" else "VIDEO READY  •  ${Uri.parse(scene.clipUri).lastPathSegment ?: "Clip attached"}", 10f, if (scene.clipUri.isNullOrBlank()) Color.rgb(255, 190, 90) else Color.rgb(100, 235, 180)))
            row.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(actionButton("EDIT") { editScene(index) }, LinearLayout.LayoutParams(dp(68), dp(40)))
            sceneContainer.addView(row, matchWrap().apply { bottomMargin = dp(6) })
        }
        renderTimeline()
    }

    private fun editScene(index: Int) {
        if (index !in scenes.indices) return
        val scene = scenes[index]
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), 0) }
        val name = editField("Scene title", 1).apply { setText(scene.title) }
        val narration = editField("Narration", 5).apply { setText(scene.narration); gravity = Gravity.TOP }
        val visual = editField("Visual prompt", 3).apply { setText(scene.visual); gravity = Gravity.TOP }
        panel.addView(label("SCENE NAME", 10f, cyan, true)); panel.addView(name, matchWrap())
        panel.addView(label("NARRATION", 10f, cyan, true).apply { setPadding(0, dp(8), 0, dp(4)) }); panel.addView(narration, matchWrap())
        panel.addView(label("VISUAL PROMPT", 10f, cyan, true).apply { setPadding(0, dp(8), 0, dp(4)) }); panel.addView(visual, matchWrap())
        val video = actionButton(if (scene.clipUri == null) "＋ CHOOSE VIDEO" else "CHANGE VIDEO") { pendingSceneIndex = index; pickVideo() }
        panel.addView(video, matchWrap().apply { topMargin = dp(8) })
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        controls.addView(actionButton("PREVIEW VIDEO") { previewScene(index) }, weightParams())
        controls.addView(actionButton("PREVIEW VOICE") { scene.narration = narration.text.toString(); previewSceneVoice(index) }, weightParams())
        panel.addView(controls, matchWrap().apply { topMargin = dp(6) })
        val order = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        order.addView(actionButton("↑ MOVE") { moveScene(index, -1) }, weightParams())
        order.addView(actionButton("↓ MOVE") { moveScene(index, 1) }, weightParams())
        order.addView(actionButton("REMOVE") { removeScene(index) }, weightParams())
        panel.addView(order, matchWrap().apply { topMargin = dp(5) })
        AlertDialog.Builder(this).setTitle("EDIT SCENE ${index + 1}").setView(panel)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("SAVE") { _, _ ->
                scene.title = name.text.toString().ifBlank { "Scene ${index + 1}" }
                scene.narration = narration.text.toString().trim()
                scene.visual = visual.text.toString().trim()
                renderScenes(); statusText.text = "Scene updated."
            }.show()
    }

    private fun renderTimeline() {
        if (!::timelineContainer.isInitialized) return
        timelineContainer.removeAllViews()
        val trackSpecs = listOf("VIDEO", "VOICE")
        trackSpecs.forEach { track ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
            line.addView(label(track, 9f, cyan, true), LinearLayout.LayoutParams(dp(48), dp(42)))
            val strip = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
            val clips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            scenes.forEachIndexed { i, scene ->
                val text = when (track) {
                    "VIDEO" -> if (scene.clipUri.isNullOrBlank()) "＋ CLIP ${i + 1}" else "▶ ${i + 1}  ${scene.title}"
                    "VOICE" -> if (scene.narration.isBlank()) "＋ VOICE ${i + 1}" else "🎙 ${i + 1}"
                    else -> "T ${i + 1}"
                }
                clips.addView(actionButton(text) { editScene(i) }, LinearLayout.LayoutParams(dp(112), dp(40)).apply { marginEnd = dp(5) })
            }
            strip.addView(clips); line.addView(strip, LinearLayout.LayoutParams(0, dp(44), 1f)); timelineContainer.addView(line, matchWrap())
        }
        val musicLine = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
        musicLine.addView(label("MUSIC", 9f, cyan, true), LinearLayout.LayoutParams(dp(48), dp(42)))
        musicLine.addView(actionButton(if (musicUri.isNullOrBlank()) "＋ ADD MUSIC TRACK" else "♫ MUSIC ATTACHED  •  CHANGE") { pickMusic() }, LinearLayout.LayoutParams(0, dp(40), 1f))
        timelineContainer.addView(musicLine, matchWrap())
        if (::musicTrackLabel.isInitialized) musicTrackLabel.text = musicUri?.let { "Music: ${Uri.parse(it).lastPathSegment ?: "Audio file selected"}" } ?: "No background music selected"
    }

    private fun pickMusic() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "audio/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, 2102)
    }

    private fun moveScene(index: Int, direction: Int) {
        syncSceneEditors(); val next = index + direction
        if (index !in scenes.indices || next !in scenes.indices) return
        val s = scenes.removeAt(index); scenes.add(next, s); renderScenes(); statusText.text = "Scene order updated."
    }

    private fun removeScene(index: Int) {
        if (index !in scenes.indices) return
        AlertDialog.Builder(this).setTitle("REMOVE SCENE?").setMessage("Remove this scene from current project?")
            .setNegativeButton("CANCEL", null).setPositiveButton("REMOVE") { _, _ -> syncSceneEditors(); scenes.removeAt(index); renderScenes(); statusText.text = "Scene removed." }.show()
    }

    private fun syncSceneEditors() {
        scenes.forEachIndexed { i, s -> sceneEditors.getOrNull(i)?.let { s.narration = it.first.text.toString().trim(); s.visual = it.second.text.toString().trim() } }
    }

    private fun pickVideo() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "video/*"; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) }
        startActivityForResult(intent, 2101)
    }

    @Deprecated("Using document picker compatibility flow")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == RESULT_OK && data?.data != null) {
            val uri = data.data!!
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                when (requestCode) {
                    2101 -> if (pendingSceneIndex in scenes.indices) {
                        scenes[pendingSceneIndex].clipUri = uri.toString(); renderScenes(); statusText.text = "Video assigned to ${scenes[pendingSceneIndex].title}."
                    }
                    2102 -> {
                        musicUri = uri.toString(); prefs.edit().putString("music_uri", musicUri).apply()
                        renderTimeline(); statusText.text = "Background music added to timeline."
                    }
                }
            } catch (e: Exception) { statusText.text = "Media selection error: ${e.message}" }
        }
        pendingSceneIndex = -1
    }

    private fun previewScene(index: Int) {
        if (index !in scenes.indices) return
        val uri = scenes[index].clipUri ?: run { toast("Select a video for this scene first"); return }
        val view = PlayerView(this).apply { useController = true; setBackgroundColor(Color.BLACK) }
        val player = ExoPlayer.Builder(this).build(); scenePreviewPlayer?.release(); scenePreviewPlayer = player
        view.player = player; player.setMediaItem(MediaItem.fromUri(Uri.parse(uri))); player.prepare(); player.play()
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8)); addView(view, LinearLayout.LayoutParams(-1, dp(230))) }
        AlertDialog.Builder(this).setTitle(scenes[index].title).setView(container).setPositiveButton("CLOSE") { _, _ -> player.release(); if (scenePreviewPlayer === player) scenePreviewPlayer = null }.setOnCancelListener { player.release(); if (scenePreviewPlayer === player) scenePreviewPlayer = null }.show()
    }

    private fun previewSceneVoice(index: Int) {
        if (index !in scenes.indices || !ttsReady) { toast("Hindi TTS not ready"); return }
        val text = scenes[index].narration.trim(); if (text.isBlank()) { toast("Scene narration is empty"); return }
        tts?.setSpeechRate(speechRate); tts?.setPitch(speechPitch); tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "scene_voice_$index")
        statusText.text = "Playing voice preview for ${scenes[index].title}."
    }

    private fun saveScenes() {
        if (scenes.isEmpty()) { toast("Generate or add scenes first"); return }
        syncSceneEditors(); autoSaveDraft()
        val array = JSONArray()
        scenes.forEach { s -> array.put(JSONObject().put("title", s.title).put("narration", s.narration).put("visual", s.visual).put("clipUri", s.clipUri ?: "").put("audioFilePath", s.audioFilePath ?: "")) }
        val project = JSONObject().put("topic", topicInput.text.toString()).put("script", scriptInput.text.toString()).put("scenes", array).put("musicUri", musicUri ?: "").put("musicVolume", musicVolume).put("publishTitle", titleInput.text.toString()).put("publishDescription", descriptionInput.text.toString()).put("publishTags", tagsInput.text.toString()).put("thumbnailPrompt", thumbnailPromptInput.text.toString()).put("savedAt", System.currentTimeMillis())
        val all = JSONArray(prefs.getString("saved_projects", "[]")); all.put(project); prefs.edit().putString("saved_projects", all.toString()).apply()
        toast("Project saved successfully"); statusText.text = "Project saved locally."
    }

    private fun loadScenes() {
        try {
            val all = JSONArray(prefs.getString("saved_projects", "[]")); if (all.length() == 0) { toast("No saved projects"); return }
            val names = Array(all.length()) { i -> "Project ${i + 1} — ${all.getJSONObject(i).optString("topic", "Untitled")}" }
            AlertDialog.Builder(this).setTitle("SAVED PROJECTS").setItems(names) { _, which ->
                val p = all.getJSONObject(which); topicInput.setText(p.optString("topic")); scriptInput.setText(p.optString("script"))
                titleInput.setText(p.optString("publishTitle")); descriptionInput.setText(p.optString("publishDescription")); tagsInput.setText(p.optString("publishTags")); thumbnailPromptInput.setText(p.optString("thumbnailPrompt"))
                musicUri = p.optString("musicUri").takeIf { it.isNotBlank() }; musicVolume = p.optDouble("musicVolume", 0.35).toFloat(); prefs.edit().putString("music_uri", musicUri).putFloat("music_volume", musicVolume).apply()
                scenes.clear(); val arr = p.optJSONArray("scenes") ?: JSONArray()
                for (i in 0 until arr.length()) { val o = arr.getJSONObject(i); scenes.add(Scene(o.optString("title", "Scene ${i + 1}"), o.optString("narration"), o.optString("visual"), o.optString("clipUri").takeIf { it.isNotBlank() }, o.optString("audioFilePath").takeIf { it.isNotBlank() })) }
                renderScenes(); renderTimeline(); autoSaveDraft(); statusText.text = "Project loaded."
            }.setNegativeButton("CLOSE", null).show()
        } catch (e: Exception) { toast("Load error: ${e.message}") }
    }

    private fun generateAllSceneAudio() {
        syncSceneEditors(); val selected = scenes.filter { it.narration.isNotBlank() }
        if (selected.isEmpty()) { toast("No scene narration available"); return }
        if (!ttsReady) { toast("Hindi TTS not ready"); return }
        statusText.text = "Generating scene audio..."
        generateSelectedSceneAudio(selected) { files -> runOnUiThread { if (files == null) statusText.text = "Some scene audio failed." else { currentExportAudioFiles = files.toMutableList(); statusText.text = "Generated ${files.size} scene audio files in temporary project storage." } } }
    }

    private fun generateSceneAudio(scene: Scene, index: Int, callback: (File?) -> Unit) {
        val text = scene.narration.trim(); if (text.isBlank() || !ttsReady) { callback(null); return }
        val file = File(cacheDir, "AURIX_Scene_${index}_${System.currentTimeMillis()}.wav"); val id = "scene_${index}_${System.currentTimeMillis()}"
        tts?.setSpeechRate(speechRate); tts?.setPitch(speechPitch)
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {}
            override fun onDone(utteranceId: String) { if (utteranceId == id) callback(if (file.exists() && file.length() > 0) file else null) }
            override fun onError(utteranceId: String) { if (utteranceId == id) callback(null) }
        })
        if (tts?.synthesizeToFile(text, Bundle(), file, id) != TextToSpeech.SUCCESS) callback(null)
    }

    private fun generateSelectedSceneAudio(selected: List<Scene>, position: Int = 0, files: MutableList<File> = mutableListOf(), callback: (List<File>?) -> Unit) {
        if (position >= selected.size) { callback(files); return }
        val scene = selected[position]; val index = scenes.indexOf(scene); if (index < 0) { callback(null); return }
        generateSceneAudio(scene, index) { file ->
            runOnUiThread {
                if (file == null) callback(null) else { scene.audioFilePath = file.absolutePath; files.add(file); generateSelectedSceneAudio(selected, position + 1, files, callback) }
            }
        }
    }

    private fun initializePreviewPlayers() {
        if (videoPreviewPlayer == null) videoPreviewPlayer = ExoPlayer.Builder(this).build().apply { volume = originalVideoVolume }
        if (narrationPreviewPlayer == null) narrationPreviewPlayer = ExoPlayer.Builder(this).build().apply { volume = narrationVolume }
        if (musicPreviewPlayer == null) musicPreviewPlayer = ExoPlayer.Builder(this).build().apply { volume = musicVolume }
        previewPlayerView?.player = videoPreviewPlayer
    }

    private fun startAudioMixerPreview() {
        syncSceneEditors(); val selected = scenes.filter { !it.clipUri.isNullOrBlank() && it.narration.isNotBlank() }
        if (selected.isEmpty()) { toast("Attach videos and narration to scenes first"); return }
        initializePreviewPlayers(); statusText.text = "Preparing synchronized audio preview..."
        generateSelectedSceneAudio(selected) { files -> runOnUiThread {
            if (files == null || files.size != selected.size) { statusText.text = "Narration generation failed."; return@runOnUiThread }
            try {
                val videoItems = mutableListOf<MediaItem>()
                selected.forEachIndexed { i, scene ->
                    val video = scene.clipUri ?: return@forEachIndexed; val vd = getVideoDurationMs(video); val ad = getAudioDurationMs(files[i]); if (vd <= 0 || ad <= 0) throw Exception("Cannot read media duration")
                    var remaining = ad; while (remaining > 0) { val d = minOf(vd, remaining); videoItems.add(MediaItem.Builder().setUri(Uri.parse(video)).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(d).build()).build()); remaining -= d }
                }
                videoPreviewPlayer?.setMediaItems(videoItems); narrationPreviewPlayer?.setMediaItems(files.map { MediaItem.fromUri(Uri.fromFile(it)) })
                videoPreviewPlayer?.prepare(); narrationPreviewPlayer?.prepare(); videoPreviewPlayer?.volume = originalVideoVolume; narrationPreviewPlayer?.volume = narrationVolume
                videoPreviewPlayer?.play(); narrationPreviewPlayer?.play()
                musicUri?.let { uri -> musicPreviewPlayer?.setMediaItem(MediaItem.fromUri(Uri.parse(uri))); musicPreviewPlayer?.prepare(); musicPreviewPlayer?.volume = musicVolume; musicPreviewPlayer?.play() }
                statusText.text = "Preview started. Tracks play together; final mix is combined during export."
            } catch (e: Exception) { statusText.text = "Preview error: ${e.message}" }
        } }
    }

    private fun stopMixer() { videoPreviewPlayer?.stop(); narrationPreviewPlayer?.stop(); musicPreviewPlayer?.stop() }
    private fun getAudioDurationMs(file: File): Long = getDuration { it.setDataSource(file.absolutePath) }
    private fun getVideoDurationMs(uri: String): Long = getDuration { it.setDataSource(this, Uri.parse(uri)) }
    private fun getDuration(setup: (MediaMetadataRetriever) -> Unit): Long { val r = MediaMetadataRetriever(); return try { setup(r); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L } catch (_: Exception) { 0L } finally { try { r.release() } catch (_: Exception) {} } }

    private fun createVolumeEffects(volume: Float): Effects {
        val v = volume.coerceIn(0f, 1f); val processor = ChannelMixingAudioProcessor()
        processor.putChannelMixingMatrix(ChannelMixingMatrix(1, 1, floatArrayOf(v)))
        processor.putChannelMixingMatrix(ChannelMixingMatrix(2, 2, floatArrayOf(v, 0f, 0f, v)))
        return Effects(listOf(processor), emptyList())
    }

    private fun createNarrationSequence(files: List<File>): EditedMediaItemSequence {
        val items = files.map { f -> EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(f))).setEffects(createVolumeEffects(narrationVolume)).build() }
        return EditedMediaItemSequence(items)
    }

    private fun createSyncedVideoItems(selected: List<Scene>, files: List<File>): List<EditedMediaItem>? {
        if (selected.size != files.size) return null
        val output = mutableListOf<EditedMediaItem>()
        selected.forEachIndexed { i, scene ->
            val uri = scene.clipUri ?: return null; val vd = getVideoDurationMs(uri); val ad = getAudioDurationMs(files[i]); if (vd <= 0 || ad <= 0) return null
            var remaining = ad
            while (remaining > 0) {
                val duration = minOf(vd, remaining)
                val item = MediaItem.Builder().setUri(Uri.parse(uri)).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(duration).build()).build()
                output.add(EditedMediaItem.Builder(item).setRemoveAudio(false).setEffects(createVolumeEffects(originalVideoVolume)).build()); remaining -= duration
            }
        }
        return output
    }

    private fun createMusicSequence(totalDurationMs: Long): EditedMediaItemSequence? {
        val uri = musicUri ?: return null
        val duration = getDuration { it.setDataSource(this, Uri.parse(uri)) }
        if (duration <= 0L || totalDurationMs <= 0L) return null
        val items = mutableListOf<EditedMediaItem>()
        var remaining = totalDurationMs
        while (remaining > 0L) {
            val segment = minOf(duration, remaining)
            val media = MediaItem.Builder().setUri(Uri.parse(uri))
                .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(segment).build()).build()
            items.add(EditedMediaItem.Builder(media).setEffects(createVolumeEffects(musicVolume)).build())
            remaining -= segment
        }
        return EditedMediaItemSequence(items)
    }

    private fun createMixedComposition(videoItems: List<EditedMediaItem>, files: List<File>): Composition {
        val sequences = mutableListOf(EditedMediaItemSequence(videoItems), createNarrationSequence(files))
        val totalMs = files.sumOf { getAudioDurationMs(it) }
        createMusicSequence(totalMs)?.let { sequences.add(it) }
        return Composition.Builder(sequences).build()
    }

    private fun generateFullHdVideo() {
        if (exportInProgress) { toast("Export already in progress"); return }
        syncSceneEditors(); val selected = scenes.filter { !it.clipUri.isNullOrBlank() && it.narration.isNotBlank() }
        if (selected.isEmpty()) { toast("Add a video and narration to at least one scene"); return }
        if (!ttsReady) { toast("Hindi TTS is not ready"); return }
        exportInProgress = true; val output = File(cacheDir, "AURIX_Video_${System.currentTimeMillis()}.mp4"); exportOutputFile = output
        statusText.text = "Generating narration for ${selected.size} scenes..."
        generateSelectedSceneAudio(selected) { files -> runOnUiThread {
            if (!exportInProgress) return@runOnUiThread
            if (files == null || files.size != selected.size) { finishExportFailure("Scene narration generation failed."); return@runOnUiThread }
            try {
                val videoItems = createSyncedVideoItems(selected, files) ?: throw Exception("Could not synchronize clips and narration")
                val composition = createMixedComposition(videoItems, files)
                val listener = object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) { saveExportedVideo(output) }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { finishExportFailure("Export failed: ${exportException.message}") }
                }
                val transformer = Transformer.Builder(this).setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC).addListener(listener).build()
                exportTransformer = transformer; statusText.text = "Rendering video. Keep AURIX open until export finishes."; transformer.start(composition, output.absolutePath)
            } catch (e: Exception) { finishExportFailure("Export error: ${e.message}") }
        } }
    }

    private fun cancelExport() {
        if (!exportInProgress) { toast("No export is running"); return }
        try { exportTransformer?.cancel() } catch (_: Exception) {}
        finishExportFailure("Export cancelled by user.")
    }

    private fun saveExportedVideo(file: File) {
        try {
            if (!file.exists() || file.length() == 0L) throw Exception("Export file is empty")
            val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, file.name); put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4"); if (Build.VERSION.SDK_INT >= 29) { put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/AURIX"); put(MediaStore.MediaColumns.IS_PENDING, 1) } }
            val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: throw Exception("Cannot create Movies/AURIX file")
            try { contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } ?: throw Exception("Cannot write output"); if (Build.VERSION.SDK_INT >= 29) contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) }
            catch (e: Exception) { contentResolver.delete(uri, null, null); throw e }
            file.delete(); exportInProgress = false; exportTransformer = null; exportOutputFile = null; statusText.text = "Video exported to Movies/AURIX"; toast("AURIX video ready")
        } catch (e: Exception) { finishExportFailure("Video save error: ${e.message}") }
    }

    private fun finishExportFailure(message: String) {
        exportInProgress = false; exportTransformer = null; exportOutputFile?.delete(); exportOutputFile = null
        if (::statusText.isInitialized) statusText.text = message
        toast(message)
    }

    private fun savePublishDetails() {
        prefs.edit().putString("publish_title", titleInput.text.toString()).putString("publish_description", descriptionInput.text.toString()).putString("publish_tags", tagsInput.text.toString()).putString("thumbnail_prompt", thumbnailPromptInput.text.toString()).apply()
        toast("Publish details saved")
    }

    private fun copyText(value: String, label: String) {
        if (value.isBlank()) { toast("$label is empty"); return }
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, value)); toast("$label copied")
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("hi", "IN")); ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
            if (ttsReady) { tts?.setSpeechRate(speechRate); tts?.setPitch(speechPitch) }
            else runOnUiThread { if (::statusText.isInitialized) statusText.text = "Hindi voice unavailable. Install Hindi voice in Android TTS settings." }
        } else ttsReady = false
    }

    override fun onDestroy() {
        scenePreviewPlayer?.release(); scenePreviewPlayer = null
        videoPreviewPlayer?.release(); videoPreviewPlayer = null
        narrationPreviewPlayer?.release(); narrationPreviewPlayer = null
        musicPreviewPlayer?.release(); musicPreviewPlayer = null
        previewPlayerView?.player = null; previewPlayerView = null
        tts?.stop(); tts?.shutdown(); tts = null
        if (!exportInProgress) exportOutputFile?.delete()
        super.onDestroy()
    }

    private fun volumeSlider(initial: Float, changed: (Float) -> Unit): SeekBar = SeekBar(this).apply {
        max = 100; progress = (initial * 100).toInt(); setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { changed(progress / 100f) }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}; override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun valueSlider(initial: Float, min: Int, maxValue: Int, changed: (Float) -> Unit): SeekBar = SeekBar(this).apply {
        max = maxValue - min; progress = ((initial * 100).toInt() - min).coerceIn(0, max)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { changed((progress + min) / 100f) }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}; override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun editField(hintText: String, lines: Int): EditText = EditText(this).apply {
        hint = hintText; setHintTextColor(Color.rgb(115, 139, 170)); setTextColor(white); textSize = 13f; minLines = lines; maxLines = maxOf(lines, 8)
        setPadding(dp(12), dp(11), dp(12), dp(11)); background = fieldBackground(); setSingleLine(false)
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false): TextView = TextView(this).apply {
        text = value; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun cardColumn() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(14), dp(14), dp(14)); background = cardBackground() }
    private fun addSection(parent: LinearLayout, title: String) { parent.addView(label(title, 10f, cyan, true).apply { letterSpacing = 0.1f; setPadding(0, dp(5), 0, dp(9)) }, matchWrap()) }
    private fun actionButton(text: String, action: () -> Unit): Button = Button(this).apply {
        this.text = text; textSize = 10f; isAllCaps = false; typeface = Typeface.DEFAULT_BOLD; setTextColor(white)
        background = GradientDrawable().apply { cornerRadius = dp(11).toFloat(); setColor(Color.rgb(18, 65, 105)); setStroke(dp(1), Color.rgb(55, 160, 220)) }
        setOnClickListener { action() }
    }
    private fun fieldBackground() = GradientDrawable().apply { cornerRadius = dp(11).toFloat(); setColor(card); setStroke(dp(1), Color.rgb(43, 86, 130)) }
    private fun cardBackground() = GradientDrawable().apply { cornerRadius = dp(13).toFloat(); setColor(card); setStroke(dp(1), Color.rgb(35, 70, 110)) }
    private fun matchWrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun weightParams() = LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(4); marginStart = dp(4) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private class SimpleTextWatcher(val changed: (String) -> Unit) : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { changed(s?.toString().orEmpty()) }
        override fun afterTextChanged(s: android.text.Editable?) {}
    }
}
