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
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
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
import androidx.media3.ui.PlayerView
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

@OptIn(UnstableApi::class)
class YouTubeStudioActivity : Activity(), TextToSpeech.OnInitListener {

    data class Scene(var title:String, var narration:String, var visual:String, var clipUri:String?=null, var audioFilePath:String?=null)

    private val scenes = mutableListOf<Scene>()
    private val prefs by lazy { getSharedPreferences("aurix_youtube_studio", MODE_PRIVATE) }
    private val bg = Color.rgb(5,9,20)
    private val panel = Color.rgb(13,22,40)
    private val panel2 = Color.rgb(18,32,55)
    private val cyan = Color.rgb(67,220,255)
    private val violet = Color.rgb(145,111,255)
    private val white = Color.WHITE
    private val muted = Color.rgb(153,174,201)

    private lateinit var topic:EditText
    private lateinit var script:EditText
    private lateinit var title:EditText
    private lateinit var description:EditText
    private lateinit var tags:EditText
    private lateinit var status:TextView
    private lateinit var sceneList:LinearLayout
    private lateinit var timeline:LinearLayout
    private lateinit var playerView:PlayerView
    private lateinit var musicLabel:TextView
    private lateinit var previewButton:Button
    private lateinit var exportButton:Button

    private var tts:TextToSpeech?=null
    private var ttsReady=false
    private var previewVideo:ExoPlayer?=null
    private var previewVoice:ExoPlayer?=null
    private var previewMusic:ExoPlayer?=null
    private var musicUri:String?=null
    private var videoVolume=0.25f
    private var voiceVolume=1f
    private var musicVolume=0.35f
    private var speechRate=1f
    private var speechPitch=1f
    private var pendingScene=-1
    private var transformer:Transformer?=null
    private var exporting=false
    private var outputFile:File?=null
    private var generatedFiles= mutableListOf<File>()

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor=bg
        window.navigationBarColor=Color.BLACK
        videoVolume=prefs.getFloat("video_volume",0.25f)
        voiceVolume=prefs.getFloat("narration_volume",1f)
        musicVolume=prefs.getFloat("music_volume",0.35f)
        speechRate=prefs.getFloat("speech_rate",1f)
        speechPitch=prefs.getFloat("speech_pitch",1f)
        musicUri=prefs.getString("music_uri",null)
        tts=TextToSpeech(this,this)
        buildUi()
        restoreDraft()
    }

    private fun buildUi(){
        val root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(bg)}
        val scroll=ScrollView(this).apply{isFillViewport=true;clipToPadding=false}
        val content=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(16),dp(16),dp(110))}
        scroll.addView(content)
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        val dock=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(12),dp(9),dp(12),dp(9));background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(Color.rgb(17,29,51),Color.rgb(7,13,27))).apply{setStroke(dp(1),Color.rgb(38,93,132))}}
        previewButton=button("▶  PREVIEW VIDEO",true){buildPreview()}
        exportButton=button("EXPORT FINAL",false){exportFinal()}
        dock.addView(previewButton,LinearLayout.LayoutParams(0,dp(52),1f).apply{marginEnd=dp(7)})
        dock.addView(exportButton,LinearLayout.LayoutParams(0,dp(52),1f).apply{marginStart=dp(7)})
        root.addView(dock,LinearLayout.LayoutParams(-1,dp(72)))
        setContentView(root)

        content.addView(text("AURIX  /  CREATOR SYSTEM",11f,cyan,true))
        content.addView(text("STUDIO PRO",30f,white,true).apply{setPadding(0,dp(4),0,0)})
        content.addView(text("RAHASYA UNLIMITED  •  VIDEO PRODUCTION WORKSPACE",10f,muted).apply{setPadding(0,0,0,dp(18))})

        section(content,"01  PROJECT & AI SCRIPT")
        val project=card()
        topic=field("Video topic",2); project.addView(topic,full().apply{bottomMargin=dp(8)})
        val aiRow = row()
        aiRow.addView(
            button("✦ GENERATE SCRIPT", true) {
                if (topic.text.isNullOrBlank()) {
                    topic.error = "Enter topic"
                } else {
                    val prompt = "Create a compelling 50-60 second Hindi YouTube Shorts script for RAHASYA UNLIMITED about: ${topic.text}. Use HOOK, INTRO, FACT 1, FACT 2, FACT 3, ENDING. Natural spoken Hindi, do not invent facts, mark uncertainty."
                    gemini(prompt) { result ->
                        script.setText(result)
                        saveDraft()
                        setStatus("AI script ready. Verify facts before publishing.")
                    }
                }
            },
            0,
            1f
        )
        aiRow.addView(button("NEW",false){newProject()},0,0.55f); project.addView(aiRow,full())
        content.addView(project,full().apply{bottomMargin=dp(14)})

        section(content,"02  SCRIPT EDITOR")
        script=field("Write or generate your Hindi narration...",8).apply{gravity=Gravity.TOP or Gravity.START}
        content.addView(script,full().apply{bottomMargin=dp(8)})
        val scriptRow=row()
        scriptRow.addView(button("LISTEN",false){speakScript()},0,1f)
        scriptRow.addView(button("DOWNLOAD VOICE",false){downloadNarration()},0,1f)
        scriptRow.addView(button("CLEAR",false){script.text.clear()},0,0.75f)
        content.addView(scriptRow,full().apply{bottomMargin=dp(14)})

        section(content,"03  SCENE BUILDER")
        val sceneCard=card()
        val sceneTools=row();sceneTools.addView(button("GENERATE SCENES",true){generateScenes()},0,1f);sceneTools.addView(button("+ ADD SCENE",false){addScene()},0,1f)
        sceneCard.addView(sceneTools,full())
        val saveLoad=row();saveLoad.addView(button("SAVE PROJECT",false){saveProject()},0,1f);saveLoad.addView(button("LOAD PROJECT",false){loadProject()},0,1f)
        sceneCard.addView(saveLoad,full().apply{topMargin=dp(7)})
        sceneList=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        sceneCard.addView(sceneList,full().apply{topMargin=dp(10)})
        content.addView(sceneCard,full().apply{bottomMargin=dp(14)})

        section(content,"04  LIVE EDITOR PREVIEW")
        val previewCard=card()
        content.addView(text("PREVIEW COMPOSITOR",11f,cyan,true),full())
        playerView=PlayerView(this).apply{useController=true;setBackgroundColor(Color.BLACK);player=null}
        previewCard.addView(playerView,LinearLayout.LayoutParams(-1,dp(310)).apply{topMargin=dp(8)})
        val transport=row();transport.addView(button("▶ PLAY",false){playPreview()},0,1f);transport.addView(button("Ⅱ PAUSE",false){pausePreview()},0,1f);transport.addView(button("■ STOP",false){stopPreview()},0,1f)
        previewCard.addView(transport,full().apply{topMargin=dp(8)})
        previewCard.addView(text("Preview combines selected clips, generated scene narration and imported music. Preview is temporary; it does not save to Gallery.",10f,muted).apply{setPadding(0,dp(8),0,0)},full())
        content.addView(previewCard,full().apply{bottomMargin=dp(14)})

        section(content,"05  MULTI-TRACK TIMELINE")
        val timelineCard=card()
        timeline=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        timelineCard.addView(timeline,full())
        val musicRow=row();musicRow.addView(button("＋ ADD MUSIC",true){pickMusic()},0,1f);musicRow.addView(button("REMOVE MUSIC",false){musicUri=null;prefs.edit().remove("music_uri").apply();renderTimeline();setStatus("Music removed.")},0,1f)
        timelineCard.addView(musicRow,full().apply{topMargin=dp(8)})
        musicLabel=text("No music selected",10f,muted).apply{setPadding(0,dp(6),0,0)};timelineCard.addView(musicLabel,full())
        content.addView(timelineCard,full().apply{bottomMargin=dp(14)})

        section(content,"06  AUDIO MIXER")
        val audio=card()
        addVolume(audio,"Original video",videoVolume){videoVolume=it;previewVideo?.volume=it;prefs.edit().putFloat("video_volume",it).apply()}
        addVolume(audio,"Narration",voiceVolume){voiceVolume=it;previewVoice?.volume=it;prefs.edit().putFloat("narration_volume",it).apply()}
        addVolume(audio,"Background music",musicVolume){musicVolume=it;previewMusic?.volume=it;prefs.edit().putFloat("music_volume",it).apply()}
        audio.addView(text("Voice speed",10f,muted,true),full().apply{topMargin=dp(8)})
        audio.addView(slider(50,150,speechRate){speechRate=it;tts?.setSpeechRate(it);prefs.edit().putFloat("speech_rate",it).apply()},full())
        audio.addView(text("Voice pitch",10f,muted,true),full())
        audio.addView(slider(50,150,speechPitch){speechPitch=it;tts?.setPitch(it);prefs.edit().putFloat("speech_pitch",it).apply()},full())
        audio.addView(button("GENERATE SCENE NARRATION",false){generateSceneAudio()},full().apply{topMargin=dp(8)})
        content.addView(audio,full().apply{bottomMargin=dp(14)})

        section(content,"07  YOUTUBE PUBLISH DETAILS")
        val publish=card();title=field("Video title",2);description=field("Description",4);tags=field("Tags separated by commas",2)
        publish.addView(text("TITLE",9f,cyan,true),full());publish.addView(title,full())
        publish.addView(text("DESCRIPTION",9f,cyan,true),full().apply{topMargin=dp(8)});publish.addView(description,full())
        publish.addView(text("TAGS",9f,cyan,true),full().apply{topMargin=dp(8)});publish.addView(tags,full())
        publish.addView(button("SAVE PUBLISH DETAILS",false){prefs.edit().putString("publish_title",title.text.toString()).putString("publish_description",description.text.toString()).putString("publish_tags",tags.text.toString()).apply();toast("Publish details saved")},full().apply{topMargin=dp(8)})
        content.addView(publish,full().apply{bottomMargin=dp(14)})

        section(content,"08  PRODUCTION STATUS")
        status=text("Ready. Add scenes, then build a preview.",11f,muted).apply{setPadding(dp(13),dp(13),dp(13),dp(13));background=shape(panel2,12,Color.rgb(38,75,112))}
        content.addView(status,full())
        content.addView(text("Export creates a rendered MP4 in Movies/AURIX. Resolution follows the source media. This editor does not claim frame-accurate trimming or direct YouTube upload.",10f,muted).apply{setPadding(0,dp(12),0,0)},full())
    }

    private fun renderScenes(){
        if(!::sceneList.isInitialized)return
        sceneList.removeAllViews()
        scenes.forEachIndexed{index,s->
            val item=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(10),dp(9),dp(8),dp(9));background=shape(panel2,12,Color.rgb(34,70,105))}
            val info=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
            info.addView(text("${index+1}. ${s.title}",12f,white,true))
            info.addView(text(if(s.clipUri.isNullOrBlank())"VIDEO MISSING" else "VIDEO ATTACHED",9f,if(s.clipUri.isNullOrBlank())Color.rgb(255,185,90) else Color.rgb(100,235,180)))
            item.addView(info,LinearLayout.LayoutParams(0,-2,1f))
            item.addView(button("EDIT"){editScene(index)},LinearLayout.LayoutParams(dp(76),dp(40)))
            sceneList.addView(item,full().apply{bottomMargin=dp(6)})
        }
        renderTimeline()
    }

    private fun renderTimeline(){
        if(!::timeline.isInitialized)return
        timeline.removeAllViews()
        listOf("VIDEO","VOICE","MUSIC").forEach{lane->
            val line=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(0,dp(4),0,dp(4))}
            line.addView(text(lane,9f,cyan,true),LinearLayout.LayoutParams(dp(54),dp(38)))
            val strip=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
            if(lane=="MUSIC") strip.addView(text(if(musicUri==null)"+ Add audio track" else "♫ Imported music track",10f,white,true).apply{setPadding(dp(12),dp(11),dp(12),dp(11));background=shape(Color.rgb(34,65,88),9,cyan)})
            else scenes.forEachIndexed{i,s->
                val value=when(lane){"VIDEO"->if(s.clipUri.isNullOrBlank())"+ CLIP ${i+1}" else "CLIP ${i+1}";else->if(s.narration.isBlank())"+ VOICE ${i+1}" else "VOICE ${i+1}"}
                strip.addView(button(value,false){editScene(i)},LinearLayout.LayoutParams(dp(100),dp(38)).apply{marginEnd=dp(5)})
            }
            val hsv=android.widget.HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false;addView(strip)}
            line.addView(hsv,LinearLayout.LayoutParams(0,dp(42),1f));timeline.addView(line,full())
        }
        if(::musicLabel.isInitialized)musicLabel.text=musicUri?.let{"Music attached: ${Uri.parse(it).lastPathSegment?:"audio file"}"}?:"No music selected"
    }

    private fun editScene(i:Int){
        if(i !in scenes.indices)return
        val s=scenes[i];val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(10),dp(4),dp(10),0)}
        val name=field("Scene title",1).apply{setText(s.title)};val narration=field("Narration text",5).apply{setText(s.narration);gravity=Gravity.TOP};val visual=field("Visual prompt",3).apply{setText(s.visual);gravity=Gravity.TOP}
        box.addView(text("SCENE TITLE",9f,cyan,true));box.addView(name,full());box.addView(text("NARRATION",9f,cyan,true));box.addView(narration,full());box.addView(text("VISUAL PROMPT",9f,cyan,true));box.addView(visual,full())
        box.addView(button(if(s.clipUri==null)"CHOOSE VIDEO CLIP" else "CHANGE VIDEO CLIP",true){pendingScene=i;pickVideo()},full())
        val move=row();move.addView(button("↑",false){moveScene(i,-1)},0,1f);move.addView(button("↓",false){moveScene(i,1)},0,1f);move.addView(button("REMOVE",false){scenes.removeAt(i);renderScenes()},0,1f);box.addView(move,full())
        AlertDialog.Builder(this).setTitle("EDIT SCENE ${i+1}").setView(box).setNegativeButton("CANCEL",null).setPositiveButton("SAVE"){_,_->s.title=name.text.toString().ifBlank{"Scene ${i+1}"};s.narration=narration.text.toString();s.visual=visual.text.toString();renderScenes()}.show()
    }

    private fun moveScene(i:Int,d:Int){val n=i+d;if(i !in scenes.indices||n !in scenes.indices)return;val s=scenes.removeAt(i);scenes.add(n,s);renderScenes()}
    private fun generateScenes(){val raw=script.text.toString().lines().map{it.trim()}.filter{it.isNotBlank()};if(raw.isEmpty()){toast("Pehle script likho");return};scenes.clear();val chunks=raw.chunked(((raw.size+5)/6).coerceAtLeast(1));chunks.forEachIndexed{i,lines->val n=lines.joinToString("\n");scenes.add(Scene("Scene ${i+1}",n,"Cinematic vertical documentary footage illustrating: $n"))};renderScenes();setStatus("${scenes.size} scenes created. Add a clip to each scene.")}
    private fun addScene(){scenes.add(Scene("Scene ${scenes.size+1}","","Cinematic vertical footage"));renderScenes()}

    private fun pickVideo() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, 2101)
    }

    private fun pickMusic() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, 2102)
    }

    @Deprecated("Document picker compatibility")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){super.onActivityResult(requestCode,resultCode,data);if(resultCode!=RESULT_OK)return;val uri=data?.data?:return;try{contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)}catch(_:Exception){};when(requestCode){2101->if(pendingScene in scenes.indices){scenes[pendingScene].clipUri=uri.toString();renderScenes();setStatus("Video attached to ${scenes[pendingScene].title}")};2102->{musicUri=uri.toString();prefs.edit().putString("music_uri",musicUri).apply();renderTimeline();setStatus("Music track added")}};pendingScene=-1}

    private fun buildPreview(){
        if(scenes.none{!it.clipUri.isNullOrBlank()}){toast("Attach at least one video clip");return}
        val voiceScenes=scenes.filter{it.narration.isNotBlank()}
        if(voiceScenes.isNotEmpty()&&!ttsReady){toast("Hindi TTS is not ready yet");return}
        setStatus("Preparing synchronized preview tracks...")
        if(voiceScenes.isEmpty()){startPlayers(emptyList());return}
        synthesizeScenes(voiceScenes,0, mutableListOf()){files->runOnUiThread{if(files==null){setStatus("Narration generation failed. Check Hindi TTS.");return@runOnUiThread};generatedFiles=files.toMutableList();startPlayers(files)}}
    }

    private fun startPlayers(voiceFiles:List<File>){
        try{
            releasePreviewPlayers()
            val videoItems=scenes.filter{!it.clipUri.isNullOrBlank()}.map{MediaItem.fromUri(Uri.parse(it.clipUri))}
            if(videoItems.isEmpty())throw Exception("No video clips selected")
            previewVideo=ExoPlayer.Builder(this).build().apply{volume=videoVolume;setMediaItems(videoItems);prepare()}
            playerView.player=previewVideo
            if(voiceFiles.isNotEmpty())previewVoice=ExoPlayer.Builder(this).build().apply{volume=voiceVolume;setMediaItems(voiceFiles.map{MediaItem.fromUri(Uri.fromFile(it))});prepare()}
            musicUri?.let{u->previewMusic=ExoPlayer.Builder(this).build().apply{volume=musicVolume;repeatMode=ExoPlayer.REPEAT_MODE_ONE;setMediaItem(MediaItem.fromUri(Uri.parse(u)));prepare()}}
            playPreview();setStatus("Preview ready. Video, narration and music are playing in the editor. This is not saved to Gallery.")
        }catch(e:Exception){setStatus("Preview error: ${e.message}")}
    }
    private fun playPreview(){previewVideo?.play();previewVoice?.play();previewMusic?.play()}
    private fun pausePreview(){previewVideo?.pause();previewVoice?.pause();previewMusic?.pause()}
    private fun stopPreview(){previewVideo?.stop();previewVoice?.stop();previewMusic?.stop()}
    private fun releasePreviewPlayers(){playerView.player=null;previewVideo?.release();previewVoice?.release();previewMusic?.release();previewVideo=null;previewVoice=null;previewMusic=null}

    private fun synthesizeScenes(list:List<Scene>,pos:Int,files:MutableList<File>,done:(List<File>?)->Unit){
        if(pos>=list.size){done(files);return};val s=list[pos];val idx=scenes.indexOf(s);val file=File(cacheDir,"aurix_preview_${System.currentTimeMillis()}_$idx.wav");val id="aurix_${System.currentTimeMillis()}_$idx"
        tts?.setSpeechRate(speechRate);tts?.setPitch(speechPitch);tts?.setOnUtteranceProgressListener(object:UtteranceProgressListener(){override fun onStart(utteranceId:String){};override fun onDone(utteranceId:String){if(utteranceId==id){s.audioFilePath=file.absolutePath;files.add(file);runOnUiThread{synthesizeScenes(list,pos+1,files,done)}}};override fun onError(utteranceId:String){if(utteranceId==id)runOnUiThread{done(null)}}})
        if(tts?.synthesizeToFile(s.narration,Bundle(),file,id)!=TextToSpeech.SUCCESS)done(null)
    }
    private fun generateSceneAudio(){val list=scenes.filter{it.narration.isNotBlank()};if(list.isEmpty()){toast("No scene narration");return};if(!ttsReady){toast("Hindi TTS not ready");return};setStatus("Generating scene narration...");synthesizeScenes(list,0, mutableListOf()){files->runOnUiThread{if(files==null)setStatus("Narration generation failed")else{generatedFiles=files.toMutableList();setStatus("Generated ${files.size} narration tracks")}}}}

    private fun exportFinal(){
        if(exporting){toast("Export already running");return}
        val selected=scenes.filter{!it.clipUri.isNullOrBlank()};if(selected.isEmpty()){toast("Add at least one video clip");return}
        val voiceScenes=selected.filter{it.narration.isNotBlank()}
        if(voiceScenes.size!=selected.size){AlertDialog.Builder(this).setTitle("NARRATION MISSING").setMessage("Some selected clips have no narration. Continue with video and optional music only?").setNegativeButton("CANCEL",null).setPositiveButton("CONTINUE"){_,_->runExport(selected,emptyList())}.show();return}
        if(!ttsReady){toast("Hindi TTS not ready");return}
        setStatus("Preparing final narration...")
        synthesizeScenes(selected,0, mutableListOf()){files->runOnUiThread{if(files==null){setStatus("Narration generation failed");return@runOnUiThread};runExport(selected,files)}}
    }
    private fun runExport(selected:List<Scene>,voiceFiles:List<File>){
        try{
            exporting=true;previewButton.isEnabled=false;exportButton.isEnabled=false
            val videoItems=selected.map{scene->val media=MediaItem.fromUri(Uri.parse(scene.clipUri!!));EditedMediaItem.Builder(media).setRemoveAudio(false).setEffects(volumeEffects(videoVolume)).build()}
            val sequences= mutableListOf(EditedMediaItemSequence(videoItems))
            if(voiceFiles.isNotEmpty())sequences.add(EditedMediaItemSequence(voiceFiles.map{EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(it))).setEffects(volumeEffects(voiceVolume)).build()}))
            val total=selected.sumOf{duration(Uri.parse(it.clipUri!!))}
            musicUri?.let{u->val d=duration(Uri.parse(u));if(d>0&&total>0){val items= mutableListOf<EditedMediaItem>();var remain=total;while(remain>0){val part=minOf(d,remain);val m=MediaItem.Builder().setUri(Uri.parse(u)).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(part).build()).build();items.add(EditedMediaItem.Builder(m).setEffects(volumeEffects(musicVolume)).build());remain-=part};sequences.add(EditedMediaItemSequence(items))}}
            val composition=Composition.Builder(sequences).build()
            val out=File(cacheDir,"AURIX_Final_${System.currentTimeMillis()}.mp4");outputFile=out
            transformer=Transformer.Builder(this).setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC).addListener(object:Transformer.Listener{
                override fun onCompleted(composition:Composition,exportResult:ExportResult){runOnUiThread{saveExport(out)}}
                override fun onError(composition:Composition,exportResult:ExportResult,exportException:ExportException){runOnUiThread{finishExport("Export failed: ${exportException.message}")}}
            }).build()
            setStatus("Rendering final MP4... Keep AURIX open until export completes.")
            transformer!!.start(composition,out.absolutePath)
        }catch(e:Exception){finishExport("Export error: ${e.message}")}
    }
    private fun volumeEffects(v:Float):Effects{val p=ChannelMixingAudioProcessor();val x=v.coerceIn(0f,1f);p.putChannelMixingMatrix(ChannelMixingMatrix(1,1,floatArrayOf(x)));p.putChannelMixingMatrix(ChannelMixingMatrix(2,2,floatArrayOf(x,0f,0f,x)));return Effects(listOf(p),emptyList())}
    private fun duration(uri:Uri):Long{val r=MediaMetadataRetriever();return try{r.setDataSource(this,uri);r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?:0L}catch(_:Exception){0L}finally{r.release()}}
    private fun saveExport(file:File){try{if(!file.exists()||file.length()==0L)throw Exception("Empty output file");val values=ContentValues().apply{put(MediaStore.MediaColumns.DISPLAY_NAME,file.name);put(MediaStore.MediaColumns.MIME_TYPE,"video/mp4");if(Build.VERSION.SDK_INT>=29){put(MediaStore.MediaColumns.RELATIVE_PATH,"${Environment.DIRECTORY_MOVIES}/AURIX");put(MediaStore.MediaColumns.IS_PENDING,1)}};val uri=contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,values)?:throw Exception("Cannot create Gallery file");try{contentResolver.openOutputStream(uri)?.use{out->file.inputStream().use{it.copyTo(out)}}?:throw Exception("Cannot write output");if(Build.VERSION.SDK_INT>=29)contentResolver.update(uri,ContentValues().apply{put(MediaStore.MediaColumns.IS_PENDING,0)},null,null)}catch(e:Exception){contentResolver.delete(uri,null,null);throw e};file.delete();finishExport("Final video saved in Movies/AURIX") }catch(e:Exception){finishExport("Save failed: ${e.message}")}}
    private fun finishExport(message:String){exporting=false;transformer=null;outputFile?.delete();outputFile=null;previewButton.isEnabled=true;exportButton.isEnabled=true;setStatus(message);toast(message)}

    private fun gemini(prompt:String,done:(String)->Unit){val key=BuildConfig.GEMINI_API_KEY;if(key.isBlank()){setStatus("Gemini API key missing. Check GitHub Secrets.");return};setStatus("Gemini is working...");Thread{var error="Unknown error";var conn:HttpURLConnection?=null;try{conn=(URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent").openConnection() as HttpURLConnection).apply{requestMethod="POST";connectTimeout=45000;readTimeout=150000;doOutput=true;setRequestProperty("Content-Type","application/json");setRequestProperty("x-goog-api-key",key)};val body=JSONObject().put("contents",JSONArray().put(JSONObject().put("parts",JSONArray().put(JSONObject().put("text",prompt))))).put("generationConfig",JSONObject().put("temperature",0.75).put("maxOutputTokens",4096));conn.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))};val code=conn.responseCode;val raw=(if(code in 200..299)conn.inputStream else conn.errorStream)?.bufferedReader()?.use{it.readText()}.orEmpty();if(code !in 200..299)throw Exception("Gemini API $code: $raw");val parts=JSONObject(raw).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")?:throw Exception("Empty Gemini response");val result=(0 until parts.length()).joinToString("\n"){parts.optJSONObject(it)?.optString("text").orEmpty()}.trim();if(result.isBlank())throw Exception("Empty script");runOnUiThread{done(result)}}catch(e:Exception){error=e.message?:"Gemini request failed";runOnUiThread{setStatus("Gemini failed: $error");toast("AI request failed")}}finally{conn?.disconnect()}}.start()}

    private fun getNarration():String=script.text.toString().lines().filter{line->val s=line.trim();s.isNotBlank()&&!s.startsWith("VISUAL",true)&&!s.startsWith("[VISUAL",true)&&!s.startsWith("NOTE:",true)}.joinToString("\n").replace("**","").replace("#","").trim()
    private fun speakScript(){val t=getNarration();if(t.isBlank()){toast("Script is empty");return};if(!ttsReady){toast("Hindi TTS not ready");return};tts?.setSpeechRate(speechRate);tts?.setPitch(speechPitch);tts?.speak(t,TextToSpeech.QUEUE_FLUSH,null,"aurix_script")}
    private fun downloadNarration(){val t=getNarration();if(t.isBlank()||!ttsReady){toast("Script narration / Hindi TTS not ready");return};val f=File(cacheDir,"AURIX_Narration_${System.currentTimeMillis()}.wav");val id="download_${System.currentTimeMillis()}";tts?.setOnUtteranceProgressListener(object:UtteranceProgressListener(){override fun onStart(utteranceId:String){};override fun onDone(utteranceId:String){if(utteranceId==id)runOnUiThread{try{saveAudio(f);setStatus("Narration saved in Downloads/AURIX")}catch(e:Exception){setStatus("Audio save failed: ${e.message}")}}};override fun onError(utteranceId:String){runOnUiThread{setStatus("TTS audio generation failed")}}});tts?.synthesizeToFile(t,Bundle(),f,id);setStatus("Generating narration audio...")}
    private fun saveAudio(f:File){val values=ContentValues().apply{put(MediaStore.MediaColumns.DISPLAY_NAME,f.name);put(MediaStore.MediaColumns.MIME_TYPE,"audio/wav");if(Build.VERSION.SDK_INT>=29)put(MediaStore.MediaColumns.RELATIVE_PATH,"${Environment.DIRECTORY_DOWNLOADS}/AURIX")};val u=contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values)?:throw Exception("Cannot create download");contentResolver.openOutputStream(u)?.use{o->f.inputStream().use{it.copyTo(o)}}?:throw Exception("Cannot write audio");f.delete()}

    private fun saveDraft(){prefs.edit().putString("draft_topic",topic.text.toString()).putString("draft_script",script.text.toString()).apply()}
    private fun restoreDraft(){topic.setText(prefs.getString("draft_topic",""));script.setText(prefs.getString("draft_script",""));title.setText(prefs.getString("publish_title",""));description.setText(prefs.getString("publish_description",""));tags.setText(prefs.getString("publish_tags",""))}
    private fun saveProject(){saveDraft();val arr=JSONArray();scenes.forEach{s->arr.put(JSONObject().put("title",s.title).put("narration",s.narration).put("visual",s.visual).put("clipUri",s.clipUri?:""))};val all=JSONArray(prefs.getString("saved_projects","[]"));all.put(JSONObject().put("topic",topic.text.toString()).put("script",script.text.toString()).put("scenes",arr).put("musicUri",musicUri?:"").put("title",title.text.toString()).put("description",description.text.toString()).put("tags",tags.text.toString()));prefs.edit().putString("saved_projects",all.toString()).apply();toast("Project saved")}
    private fun loadProject(){val all=JSONArray(prefs.getString("saved_projects","[]"));if(all.length()==0){toast("No saved projects");return};val names=Array(all.length()){i->"${i+1}. ${all.getJSONObject(i).optString("topic","Untitled")}"};AlertDialog.Builder(this).setTitle("LOAD PROJECT").setItems(names){_,i->val p=all.getJSONObject(i);topic.setText(p.optString("topic"));script.setText(p.optString("script"));title.setText(p.optString("title"));description.setText(p.optString("description"));tags.setText(p.optString("tags"));musicUri=p.optString("musicUri").takeIf{it.isNotBlank()};val a=p.optJSONArray("scenes")?:JSONArray();scenes.clear();for(n in 0 until a.length()){val s=a.getJSONObject(n);scenes.add(Scene(s.optString("title"),s.optString("narration"),s.optString("visual"),s.optString("clipUri").takeIf{it.isNotBlank()}))};prefs.edit().putString("music_uri",musicUri).apply();renderScenes()}.setNegativeButton("CLOSE",null).show()}
    private fun newProject(){if(exporting){toast("Export in progress");return};topic.text.clear();script.text.clear();scenes.clear();title.text.clear();description.text.clear();tags.text.clear();renderScenes();stopPreview();setStatus("New project ready")}

    override fun onInit(result:Int){if(result==TextToSpeech.SUCCESS){val lang=tts?.setLanguage(Locale("hi","IN"));ttsReady=lang!=TextToSpeech.LANG_MISSING_DATA&&lang!=TextToSpeech.LANG_NOT_SUPPORTED;if(ttsReady){tts?.setSpeechRate(speechRate);tts?.setPitch(speechPitch)}else runOnUiThread{if(::status.isInitialized)setStatus("Hindi voice unavailable. Install Hindi voice in Android TTS settings.")}}else ttsReady=false}
    override fun onDestroy(){releasePreviewPlayers();tts?.stop();tts?.shutdown();tts=null;if(!exporting)outputFile?.delete();super.onDestroy()}

    private fun addVolume(parent:LinearLayout,name:String,value:Float,change:(Float)->Unit){parent.addView(text(name,10f,white,true),full().apply{topMargin=dp(7)});parent.addView(SeekBar(this).apply{max=100;progress=(value*100).toInt();setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{override fun onProgressChanged(s:SeekBar?,p:Int,user:Boolean){if(user)change(p/100f)};override fun onStartTrackingTouch(s:SeekBar?){};override fun onStopTrackingTouch(s:SeekBar?){}})},full())}
    private fun slider(min:Int,max:Int,value:Float,change:(Float)->Unit)=SeekBar(this).apply{this.max=max-min;progress=((value*100).toInt()-min).coerceIn(0,this.max);setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{override fun onProgressChanged(s:SeekBar?,p:Int,user:Boolean){if(user)change((p+min)/100f)};override fun onStartTrackingTouch(s:SeekBar?){};override fun onStopTrackingTouch(s:SeekBar?){}})}
    private fun section(parent:LinearLayout,s:String){parent.addView(text(s,10f,cyan,true).apply{letterSpacing=.12f;setPadding(0,dp(4),0,dp(8))},full())}
    private fun card()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(13),dp(13),dp(13),dp(13));background=shape(panel,17,Color.rgb(34,68,105))}
    private fun row()=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    private fun full()=LinearLayout.LayoutParams(-1,-2)
    private fun text(s:String,size:Float,color:Int,bold:Boolean=false)=TextView(this).apply{text=s;textSize=size;setTextColor(color);if(bold)typeface=Typeface.DEFAULT_BOLD}
    private fun field(h:String,lines:Int)=EditText(this).apply{hint=h;setHintTextColor(Color.rgb(105,130,160));setTextColor(white);textSize=13f;minLines=lines;maxLines=maxOf(lines,8);setPadding(dp(12),dp(10),dp(12),dp(10));background=shape(Color.rgb(8,16,31),11,Color.rgb(43,84,124));setSingleLine(false)}
    private fun button(s:String,primary:Boolean=false,action:()->Unit):Button=Button(this).apply{text=s;textSize=10f;isAllCaps=false;typeface=Typeface.DEFAULT_BOLD;setTextColor(white);background=shape(if(primary)Color.rgb(15,91,130) else Color.rgb(25,44,70),12,if(primary)cyan else Color.rgb(54,93,132));setOnClickListener{action()}}
    private fun LinearLayout.addView(v:View,weight:Int,ratio:Float){addView(v,LinearLayout.LayoutParams(0,dp(47),ratio).apply{marginEnd=dp(5)})}
    private fun shape(color:Int,radius:Int,stroke:Int)=GradientDrawable().apply{setColor(color);cornerRadius=dp(radius).toFloat();setStroke(dp(1),stroke)}
    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
    private fun setStatus(s:String){if(::status.isInitialized)status.text=s}
    private fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_SHORT).show()
}
