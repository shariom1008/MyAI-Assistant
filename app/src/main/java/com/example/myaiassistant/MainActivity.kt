package com.example.myaiassistant

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import android.widget.EditText

private data class AurixChatMessage(
    val role: String,
    val text: String,
    val timestamp: Long = System.currentTimeMillis()
)

private data class AurixConversation(
    val id: String,
    var title: String,
    val createdAt: Long,
    var updatedAt: Long,
    val messages: MutableList<AurixChatMessage> = mutableListOf()
)
class MainActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var aurixUi: AurixOriginalUi
    private lateinit var drawer: LinearLayout

    private var active = false
    private var currentPage = "Home"

    private val historyPrefs by lazy {
        getSharedPreferences("aurix_history", MODE_PRIVATE)
    }
    private val chatPrefs by lazy {
    getSharedPreferences("aurix_chats", MODE_PRIVATE)
}

private var currentConversationId: String? = null

    private val bgTop = Color.rgb(2, 12, 28)
    private val bgBottom = Color.rgb(9, 2, 25)
    private val cyan = Color.rgb(80, 220, 255)
    private val muted = Color.rgb(105, 155, 190)
    private val white = Color.WHITE

    private val uiCallbacks =
        object : AurixOriginalUi.Callbacks {
            override fun onMenu() { toggleDrawer() }
            override fun onVoice() { startListeningOnce() }
            override fun onYouTube() { openUrl("https://www.youtube.com") }
            override fun onSearch() { openUrl("https://www.google.com") }
            override fun onMusic() { openUrl("https://music.youtube.com") }
            override fun onWeather() { openUrl("https://www.google.com/search?q=weather") }
            override fun onCall() {
                try { startActivity(Intent(Intent.ACTION_DIAL)) } catch (_: Exception) {}
            }
            override fun onMessages() {
                try { startActivity(Intent(Intent.ACTION_SENDTO).apply { data = Uri.parse("smsto:") }) } catch (_: Exception) {}
            }
            override fun onApps() { performAppsAction() }
            override fun onMore() { showMoreApps() }
            override fun onHome() { navigate("Home") }
            override fun onHistory() { navigate("History") }
            override fun onChat() { navigate("Chat") }
            override fun onAurix() { navigate("AURIX") }
            override fun onShortcuts() { navigate("Shortcuts") }
            override fun onSettings() { navigate("Settings") }
        }

    private val aurixReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != AurixService.ACTION_EVENT) return
                val type = intent.getStringExtra(AurixService.EXTRA_TYPE)
                val text = intent.getStringExtra(AurixService.EXTRA_TEXT) ?: ""
                when (type) {
                    AurixService.TYPE_STATUS -> updateStatus(text)
                    AurixService.TYPE_COMMAND -> {
                        updateStatus("THINKING")
                        if (text.isNotBlank()) {
                            addHistoryItem("YOU", text)
                            runOnUiThread {
                                if (::aurixUi.isInitialized) aurixUi.addUserMessage(text)
                            }
                        }
                    }
                    AurixService.TYPE_SPEAK -> {
                        updateStatus("RESPONDING")
                        if (text.isNotBlank()) {
                            addHistoryItem("AURIX", text)
                            runOnUiThread {
                                if (::aurixUi.isInitialized) aurixUi.addAurixMessage(text)
                            }
                        }
                    }
                }
            }
        }

    private val homeReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != "com.example.myaiassistant.GO_HOME") return
                goToHomeScreen()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(3, 6, 15)
        window.navigationBarColor = Color.BLACK
        createInterface()
        registerAurixReceiver()
        registerReceiver(
            homeReceiver,
            IntentFilter("com.example.myaiassistant.GO_HOME"),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                Context.RECEIVER_NOT_EXPORTED else 0
        )
        requestMicrophonePermission()
        updateInterface()
    }

    private fun createInterface() {
        root = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(bgTop, Color.rgb(1, 5, 16), bgBottom)
            )
        }

        setContentView(root)

        aurixUi = AurixOriginalUi(this, uiCallbacks)
        val uiView = aurixUi.build()

        // LIVE BACKGROUND ONLY:
        // Keep AurixOriginalUi completely untouched. The animation is a
        // separate sibling behind it. No transparency is applied to the UI.
        val liveBackground = UnderwaterLiveBackground(this).apply {
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        root.addView(
            liveBackground,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        root.addView(
            uiView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
    }

    private fun requestMicrophonePermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 500)
        else startAurixService()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 500) return
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED)
            startAurixService()
        else { active = false; updateStatus("READY") }
    }

    private fun startAurixService() {
        val intent = Intent(this, AurixService::class.java).apply { action = AurixService.ACTION_START }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ContextCompat.startForegroundService(this, intent)
            else startService(intent)
            active = true
            updateStatus("LISTENING")
        } catch (_: Exception) {
            active = false
            updateStatus("START FAILED")
        }
    }

    private fun startListeningOnce() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestMicrophonePermission()
            return
        }
        val intent = Intent(this, AurixService::class.java).apply { action = AurixService.ACTION_LISTEN_ONCE }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ContextCompat.startForegroundService(this, intent)
            else startService(intent)
            active = true
            updateStatus("LISTENING")
        } catch (_: Exception) {
            active = false
            updateStatus("READY")
        }
    }

    private fun updateStatus(status: String) {
        runOnUiThread {
            if (!::aurixUi.isInitialized) return@runOnUiThread
            val clean = status.uppercase()
            when {
                clean.contains("LISTEN") -> aurixUi.setListeningState()
                clean.contains("THINK") || clean.contains("PROCESS") -> aurixUi.setThinkingState()
                clean.contains("EXECUT") -> aurixUi.setThinkingState()
                clean.contains("RESPOND") || clean.contains("SPEAK") -> aurixUi.setThinkingState()
                else -> aurixUi.setReadyState()
            }
        }
    }

    private fun updateInterface() {
        if (!::aurixUi.isInitialized) return
        if (active) aurixUi.setListeningState() else aurixUi.setReadyState()
    }

    private fun navigate(label: String) {
        currentPage = label
        when (label) {
            "Home", "AURIX" -> closePageOverlay()
            "History" -> showHistoryPage()
            "Chat" -> showChatPage()
            "Shortcuts" -> showShortcutsPage()
            "Settings" -> showSettingsPage()
        }
    }

    private fun closePageOverlay() {
        root.findViewWithTag<View>("AURIX_PAGE")?.let { root.removeView(it) }
        currentPage = "Home"
    }
    private fun showHistoryPage() {
    val overlay = createPageOverlay("HISTORY")
    val content = overlay.second

    addSectionTitle(content, "YOUR CONVERSATIONS")

    val searchBox = android.widget.EditText(this).apply {
        hint = "Search conversations..."
        textSize = 14f
        setSingleLine(true)
        setHintTextColor(Color.rgb(125, 150, 180))
        setTextColor(Color.WHITE)
        setPadding(dp(14), 0, dp(14), 0)
        background = roundedBackground(
            Color.rgb(15, 28, 52),
            Color.rgb(45, 85, 125)
        )
    }

    content.addView(
        searchBox,
        LinearLayout.LayoutParams(-1, dp(48)).apply {
            bottomMargin = dp(12)
        }
    )

    val newChat = TextView(this).apply {
        text = "+   NEW CHAT"
        textSize = 13f
        gravity = Gravity.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
        background = roundedBackground(
            Color.rgb(20, 100, 155),
            Color.rgb(70, 200, 255)
        )

        setOnClickListener {
            createNewConversation()
            aurixUi.conversationBox.removeAllViews()

            val welcome =
                "Hello boss! Nayi conversation shuru karein?"

            aurixUi.addAurixMessage(welcome)
            saveConversationMessage("AURIX", welcome)

            navigate("Home")
        }
    }

    content.addView(
        newChat,
        LinearLayout.LayoutParams(-1, dp(48)).apply {
            bottomMargin = dp(16)
        }
    )

    val listContainer = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    content.addView(
        listContainer,
        LinearLayout.LayoutParams(-1, -2)
    )

    fun renderChats(query: String) {
        listContainer.removeAllViews()

        val chats = getAllConversations().filter { chat ->
            val title = chat.optString("title", "")
            val messages = chat.optJSONArray("messages")
            var matched = title.contains(query, true)

            if (messages != null) {
                for (i in 0 until messages.length()) {
                    val messageText = messages.optJSONObject(i)
                        ?.optString("text", "")
                        .orEmpty()

                    if (messageText.contains(query, true)) {
                        matched = true
                        break
                    }
                }
            }
            matched
        }

        if (chats.isEmpty()) {
            addMessageCard(
                listContainer,
                "AURIX",
                "No conversations found.",
                true
            )
            return
        }

        chats.forEach { chat ->
            val id = chat.optString("id")
            val title = chat.optString("title", "New Chat")
            val messages = chat.optJSONArray("messages")
            val count = messages?.length() ?: 0
            val lastMessage = if (count > 0) {
    messages?.optJSONObject(count - 1)
        ?.optString("text", "")
        .orEmpty()
} else {
    "No messages yet"
}

val preview = lastMessage.take(65)

val chatDate = java.text.SimpleDateFormat(
    "dd MMM yyyy, hh:mm a",
    java.util.Locale.getDefault()
).format(
    java.util.Date(chat.optLong("updatedAt", 0L))
)

            val item = TextView(this).apply {
                text = "$title\n$count messages"
                textSize = 13f
                setTextColor(Color.WHITE)
                setPadding(dp(14), dp(14), dp(14), dp(14))

                background = roundedBackground(
                    Color.rgb(14, 25, 48),
                    Color.rgb(40, 75, 110)
                )

                setOnClickListener {
                    val conversation = loadConversation(id)
                        ?: return@setOnClickListener

                    aurixUi.conversationBox.removeAllViews()

                    val loadedMessages =
                        conversation.optJSONArray("messages")

                    if (loadedMessages != null) {
                        for (i in 0 until loadedMessages.length()) {
                            val message =
                                loadedMessages.optJSONObject(i)

                            val role =
                                message?.optString("role", "").orEmpty()

                            val text =
                                message?.optString("text", "").orEmpty()

                            if (role == "YOU") {
                                aurixUi.addUserMessage(text)
                            } else if (role == "AURIX") {
                                aurixUi.addAurixMessage(text)
                            }
                        }
                    }

                    navigate("Home")
                }

                setOnLongClickListener {
    val options = arrayOf("RENAME CHAT", "DELETE CHAT")

    android.app.AlertDialog.Builder(this@MainActivity)
        .setTitle(title)
        .setItems(options) { _, which ->

            if (which == 0) {
                val input = android.widget.EditText(this@MainActivity).apply {
                    setText(title)
                    setSelection(text.length)
                    hint = "Enter chat name"
                }

                android.app.AlertDialog.Builder(this@MainActivity)
                    .setTitle("Rename Conversation")
                    .setView(input)
                    .setNegativeButton("CANCEL", null)
                    .setPositiveButton("SAVE") { _, _ ->
                        val newTitle = input.text.toString().trim()

                        if (newTitle.isNotEmpty()) {
                            chat.put("title", newTitle)

                            chatPrefs.edit()
                                .putString(id, chat.toString())
                                .apply()

                            renderChats(searchBox.text.toString())
                        }
                    }
                    .show()

            } else if (which == 1) {
                android.app.AlertDialog.Builder(this@MainActivity)
                    .setTitle("Delete conversation?")
                    .setMessage("This conversation will be permanently deleted.")
                    .setNegativeButton("CANCEL", null)
                    .setPositiveButton("DELETE") { _, _ ->
                        chatPrefs.edit().remove(id).apply()

                        if (currentConversationId == id) {
                            currentConversationId = null
                        }

                        renderChats(searchBox.text.toString())
                    }
                    .show()
            }
        }
        .show()

    true
                }
                            }

            listContainer.addView(
                item,
                LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = dp(9)
                }
            )
        }
    }

    renderChats("")

    searchBox.addTextChangedListener(
        object : android.text.TextWatcher {
            override fun beforeTextChanged(
                s: CharSequence?, start: Int, count: Int, after: Int
            ) {}

            override fun onTextChanged(
                s: CharSequence?, start: Int, before: Int, count: Int
            ) {
                renderChats(s?.toString().orEmpty())
            }

            override fun afterTextChanged(
                s: android.text.Editable?
            ) {}
        }
    )
    }
            
    private fun showShortcutsPage() {
        val overlay = createPageOverlay("SHORTCUTS")
        val content = overlay.second
        addSectionTitle(content, "AURIX SHORTCUTS")
        addShortcut(content, "♫", "MUSIC", "Open YouTube Music") { openUrl("https://music.youtube.com") }
        addShortcut(content, "⌕", "WEB SEARCH", "Open Google Search") { openUrl("https://www.google.com") }
        addShortcut(content, "☁", "WEATHER", "Open current weather") { openUrl("https://www.google.com/search?q=weather") }
        addShortcut(content, "+", "NEW CONVERSATION", "Start a fresh conversation") {
    createNewConversation()
    aurixUi.conversationBox.removeAllViews()

    val welcome = "Hello boss! Nayi conversation shuru karein?"
    aurixUi.addAurixMessage(welcome)
    saveConversationMessage("AURIX", welcome)

    navigate("Home")
        }
    }

    private fun showSettingsPage() {
        val overlay = createPageOverlay("SETTINGS")
        val content = overlay.second
        addSectionTitle(content, "ACCOUNT")
        val user = FirebaseAuth.getInstance().currentUser
        addSettingsRow(content, "GOOGLE ACCOUNT", user?.email ?: "Not signed in")
        addSettingsRow(content, "PLAN", "AURIX Free")
        addSettingsRow(content, "VOICE MODE", "Wake word: AURIX • Tap backup available")
        addSettingsRow(content, "SYSTEM", "AURIX Core Online")
        addSectionTitle(content, "ACCOUNT ACTIONS")
        val signOut = TextView(this).apply {
            text = "SIGN OUT OF AURIX"; textSize = 11f; gravity = Gravity.CENTER
            setTextColor(Color.rgb(255,145,170))
            background = roundedBackground(Color.argb(30,180,40,80), Color.rgb(180,65,100))
            setOnClickListener {
                FirebaseAuth.getInstance().signOut()
                startActivity(Intent(this@MainActivity, AuthActivity::class.java))
                finish()
            }
        }
        content.addView(signOut, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)))
    }

    
private fun showChatPage() {
    window.setSoftInputMode(
        android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
    )

    val overlay = createPageOverlay("AURIX CHAT", scrollable = false)
    val content = overlay.second

    val chatArea = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(12), dp(16), dp(12))
    }

    val scrollView = ScrollView(this).apply {
        isFillViewport = true
        clipToPadding = false
        addView(chatArea)
    }

    val inputRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.BOTTOM
        setPadding(dp(12), dp(8), dp(12), dp(10))
        setBackgroundColor(Color.rgb(24, 29, 40))
    }

    val input = EditText(this).apply {
        hint = "Message AURIX"
        setTextColor(Color.WHITE)
        setHintTextColor(Color.rgb(155, 160, 175))
        textSize = 15f
        setSingleLine(false)
        maxLines = 4
        minLines = 1
        inputType = android.text.InputType.TYPE_CLASS_TEXT or
            android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = roundedBackground(
            Color.rgb(38, 43, 55),
            Color.rgb(65, 73, 90)
        )
    }

    val send = TextView(this).apply {
        text = "↑"
        textSize = 25f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        background = roundedBackground(
            Color.rgb(30, 110, 190),
            Color.rgb(80, 170, 255)
        )
    }

    fun addMessage(role: String, message: String) {
        val messageBlock = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(10), dp(2), dp(14))
        }

        val heading = TextView(this@MainActivity).apply {
            text = if (role == "YOU") "You" else "AURIX"
            textSize = 13f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(
                if (role == "YOU") Color.rgb(125, 185, 255)
                else Color.rgb(125, 205, 170)
            )
        }

        val body = TextView(this@MainActivity).apply {
            text = message
            textSize = 15f
            setTextColor(Color.rgb(235, 237, 242))
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(0, dp(5), 0, 0)
            setTextIsSelectable(true)
        }

        messageBlock.addView(heading)
        messageBlock.addView(body)

        chatArea.addView(
            messageBlock,
            LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(8)
            }
        )

        scrollView.post {
            scrollView.fullScroll(View.FOCUS_DOWN)
        }
    }

    fun sendMessage() {
        val typedText = input.text.toString().trim()

        if (typedText.isEmpty() || !send.isEnabled) return

        if (currentConversationId == null) {
            createNewConversation()
        }

        val history = mutableListOf<Pair<String, String>>()
        val conversationId = currentConversationId
        val stored = conversationId?.let {
            chatPrefs.getString(it, null)
        }

        if (stored != null) {
            val messages = org.json.JSONObject(stored)
                .optJSONArray("messages")

            if (messages != null) {
                for (i in 0 until messages.length()) {
                    val item = messages.optJSONObject(i) ?: continue
                    val role = item.optString("role")
                    val message = item.optString("text")

                    if (role == "YOU") {
                        history.add(Pair("User", message))
                    } else if (role == "AURIX") {
                        history.add(Pair("AURIX", message))
                    }
                }
            }
        }

        addMessage("YOU", typedText)
        saveConversationMessage("YOU", typedText)
        input.text.clear()

        send.isEnabled = false
        send.text = "…"

        AurixAI.askChat(typedText, history) { answer ->
            addMessage("AURIX", answer)
            saveConversationMessage("AURIX", answer)
            send.isEnabled = true
            send.text = "↑"
        }
    }

    send.setOnClickListener {
        sendMessage()
    }

    input.setOnEditorActionListener { _, actionId, _ ->
        if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEND) {
            sendMessage()
            true
        } else {
            false
        }
    }

    addMessage("AURIX", "Hello boss! AURIX Chat Mode is ready.")

    inputRow.addView(
        input,
        LinearLayout.LayoutParams(0, -2, 1f).apply {
            marginEnd = dp(8)
        }
    )

    inputRow.addView(
        send,
        LinearLayout.LayoutParams(dp(46), dp(46))
    )

    content.addView(
        scrollView,
        LinearLayout.LayoutParams(-1, 0, 1f)
    )

    content.addView(
        inputRow,
        LinearLayout.LayoutParams(-1, -2)
    )
}

private fun createPageOverlay(
    title: String,
    scrollable: Boolean = true
): Pair<FrameLayout, LinearLayout> {

    root.findViewWithTag<View>("AURIX_PAGE")?.let {
        root.removeView(it)
    }

    val overlay = FrameLayout(this).apply {
        tag = "AURIX_PAGE"
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(bgTop, Color.rgb(1, 5, 18), bgBottom)
        )
    }

    root.addView(
        overlay,
        FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        )
    )

    val content = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(28), dp(18), dp(30))
    }

    if (scrollable) {
        val scroll = ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
        }

        overlay.addView(
            scroll,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        scroll.addView(content)
    } else {
        overlay.addView(
            content,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
    }

    val back = TextView(this).apply {
        text = "‹   AURIX"
        textSize = 14f
        gravity = Gravity.CENTER_VERTICAL
        setTextColor(cyan)
        setOnClickListener {
            root.removeView(overlay)
            currentPage = "Home"
        }
    }

    content.addView(
        back,
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(48)
        )
    )

    val heading = TextView(this).apply {
        text = title
        textSize = 23f
        letterSpacing = 0.12f
        setTextColor(white)
        setPadding(0, dp(10), 0, dp(8))
    }

    content.addView(heading)

    return overlay to content
}


    private fun addShortcut(parent: LinearLayout, icon: String, title: String, description: String, action: () -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14),dp(12),dp(14),dp(12))
            background = roundedBackground(Color.argb(34,40,90,155), Color.rgb(45,120,185))
            setOnClickListener { action() }
        }
        val iconView = TextView(this).apply { text = icon; textSize = 24f; gravity = Gravity.CENTER; setTextColor(cyan) }
        card.addView(iconView, LinearLayout.LayoutParams(dp(55),dp(55)))
        val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12),0,0,0) }
        card.addView(details, LinearLayout.LayoutParams(0,dp(55),1f))
        details.addView(TextView(this).apply { text = title; textSize = 11f; setTextColor(white) })
        details.addView(TextView(this).apply { text = description; textSize = 9f; setTextColor(muted); setPadding(0,dp(5),0,0) })
        parent.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(82)).apply { bottomMargin=dp(10) })
    }

    private fun addSettingsRow(parent: LinearLayout, title: String, value: String) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16),dp(13),dp(16),dp(13))
            background = roundedBackground(Color.argb(32,40,85,145), Color.rgb(35,100,155))
        }
        card.addView(TextView(this).apply { text=title; textSize=8f; setTextColor(cyan) })
        card.addView(TextView(this).apply { text=value; textSize=13f; setTextColor(white); setPadding(0,dp(6),0,0) })
        parent.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin=dp(10) })
    }

    private fun addHistoryItem(role: String, text: String) {
        val items = getRecentHistory().toMutableList()
        items.add(role to text)
        while (items.size > 50) items.removeAt(0)
        val encoded = items.joinToString("\n") { "${it.first}\t${it.second.replace("\n"," ")}" }
        historyPrefs.edit().putString("items", encoded).apply()
        saveConversationMessage(role, text)
    }

    private fun getRecentHistory(): List<Pair<String,String>> {
        val raw = historyPrefs.getString("items","").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.lines().mapNotNull { line ->
            val split=line.split("\t",limit=2)
            if (split.size==2) split[0] to split[1] else null
        }
    }
    private fun createNewConversation(): String {
    val id = java.util.UUID.randomUUID().toString()
    val now = System.currentTimeMillis()

    val conversation = AurixConversation(
        id = id,
        title = "New Chat",
        createdAt = now,
        updatedAt = now
    )

    val json = org.json.JSONObject().apply {
        put("id", conversation.id)
        put("title", conversation.title)
        put("createdAt", conversation.createdAt)
        put("updatedAt", conversation.updatedAt)
        put("messages", org.json.JSONArray())
    }

    chatPrefs.edit()
        .putString(id, json.toString())
        .apply()

    currentConversationId = id
    return id
    }
    private fun saveConversationMessage(role: String, text: String) {
    var id = currentConversationId

    if (id == null || chatPrefs.getString(id, null) == null) {
        id = createNewConversation()
    }

    val json = org.json.JSONObject(
        chatPrefs.getString(id, "{}")
    )

    val messages = json.optJSONArray("messages")
        ?: org.json.JSONArray()

    messages.put(
        org.json.JSONObject().apply {
            put("role", role)
            put("text", text)
            put("timestamp", System.currentTimeMillis())
        }
    )

    json.put("messages", messages)
    json.put("updatedAt", System.currentTimeMillis())

    if (json.optString("title") == "New Chat" && role == "YOU") {
        json.put("title", text.take(40))
    }

    chatPrefs.edit()
        .putString(id, json.toString())
        .apply()
    }
    private fun getAllConversations(): List<org.json.JSONObject> {
    return chatPrefs.all.values
        .mapNotNull { value ->
            try {
                org.json.JSONObject(value.toString())
            } catch (_: Exception) {
                null
            }
        }
        .sortedByDescending {
            it.optLong("updatedAt", 0L)
        }
    }
    private fun loadConversation(id: String): org.json.JSONObject? {
    val raw = chatPrefs.getString(id, null) ?: return null

    return try {
        val conversation = org.json.JSONObject(raw)
        currentConversationId = id
        conversation
    } catch (_: Exception) {
        null
    }
    }

    private fun toggleDrawer() {
        if (::drawer.isInitialized && drawer.visibility==View.VISIBLE) { drawer.visibility=View.GONE; return }
        if (!::drawer.isInitialized) createDrawer()
        drawer.visibility=View.VISIBLE
    }

    
private fun createDrawer() {

    drawer = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(22), dp(16), dp(16))

        background = GradientDrawable().apply {
            setColor(Color.rgb(8, 15, 27))
            cornerRadii = floatArrayOf(
                0f, 0f,
                dp(18).toFloat(), dp(18).toFloat(),
                dp(18).toFloat(), dp(18).toFloat(),
                0f, 0f
            )
            setStroke(dp(1), Color.rgb(35, 53, 72))
        }

        elevation = dp(16).toFloat()
    }

    root.addView(
        drawer,
        FrameLayout.LayoutParams(
            dp(288),
            FrameLayout.LayoutParams.MATCH_PARENT,
            Gravity.START
        )
    )

    // HEADER
    val header = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(4), dp(4), dp(16))
    }

    val brand = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    brand.addView(TextView(this).apply {
        text = "AURIX"
        textSize = 23f
        letterSpacing = 0.16f
        typeface = android.graphics.Typeface.create(
            "sans-serif-medium",
            android.graphics.Typeface.NORMAL
        )
        setTextColor(Color.rgb(239, 245, 252))
    })

    brand.addView(TextView(this).apply {
        text = "INTELLIGENCE CORE"
        textSize = 9f
        letterSpacing = 0.18f
        setTextColor(Color.rgb(111, 151, 177))
        setPadding(0, dp(3), 0, 0)
    })

    header.addView(
        brand,
        LinearLayout.LayoutParams(0, -2, 1f)
    )

    header.addView(TextView(this).apply {
        text = "×"
        textSize = 27f
        gravity = Gravity.CENTER
        setTextColor(Color.rgb(165, 183, 200))
        setOnClickListener {
            drawer.visibility = View.GONE
        }
    }, LinearLayout.LayoutParams(dp(42), dp(48)))

    drawer.addView(
        header,
        LinearLayout.LayoutParams(-1, dp(76))
    )

    // SUBTLE HEADER DIVIDER
    drawer.addView(View(this).apply {
        setBackgroundColor(Color.rgb(35, 53, 72))
    }, LinearLayout.LayoutParams(-1, dp(1)))

    // SCROLLABLE MENU AREA
    val scrollView = android.widget.ScrollView(this).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
    }

    val menu = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(10), 0, dp(14))
    }

    scrollView.addView(
        menu,
        android.widget.ScrollView.LayoutParams(
            android.widget.ScrollView.LayoutParams.MATCH_PARENT,
            android.widget.ScrollView.LayoutParams.WRAP_CONTENT
        )
    )

    drawer.addView(
        scrollView,
        LinearLayout.LayoutParams(0, 0, 1f)
    )

    // SECTION LABEL
    fun addSection(title: String) {
        menu.addView(TextView(this).apply {
            text = title
            textSize = 9f
            letterSpacing = 0.15f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(105, 137, 162))
            setPadding(dp(10), dp(18), 0, dp(7))
        })
    }

    // SECTION DIVIDER
    fun addSectionDivider() {
        menu.addView(View(this).apply {
            setBackgroundColor(Color.rgb(35, 49, 66))
        }, LinearLayout.LayoutParams(-1, dp(1)).apply {
            topMargin = dp(10)
            bottomMargin = dp(4)
        })
    }

    // WORKSPACE
    addSection("WORKSPACE")

    addDrawerItem(menu, "⌂", "Home") {
        drawer.visibility = View.GONE
        navigate("Home")
    }

    addDrawerItem(menu, "◷", "History") {
        drawer.visibility = View.GONE
        navigate("History")
    }

    addDrawerItem(menu, "✧", "Shortcuts") {
        drawer.visibility = View.GONE
        navigate("Shortcuts")
    }

    addSectionDivider()

    // AI TOOLS
    addSection("AI TOOLS")

    addDrawerItem(menu, "▶", "AI YouTube Studio") {
        drawer.visibility = View.GONE
        startActivity(Intent(this, YouTubeStudioActivity::class.java))
    }

    addDrawerItem(menu, "♫", "Music") {
        drawer.visibility = View.GONE
        openUrl("https://music.youtube.com")
    }

    addDrawerItem(menu, "▦", "Apps") {
        drawer.visibility = View.GONE
        performAppsAction()
    }

    addDrawerItem(menu, "•••", "More Apps") {
        drawer.visibility = View.GONE
        performAppsAction()
    }

    addSectionDivider()

    // PERSONAL
    addSection("PERSONAL")

    addDrawerItem(menu, "+", "New Conversation") {
        createNewConversation()
        aurixUi.conversationBox.removeAllViews()

        val welcome = "Hello boss! Nayi conversation shuru karein?"
        aurixUi.addAurixMessage(welcome)
        saveConversationMessage("AURIX", welcome)

        drawer.visibility = View.GONE
        navigate("Home")
    }

    addDrawerItem(menu, "⚙", "Settings") {
        drawer.visibility = View.GONE
        navigate("Settings")
    }

    // ACCOUNT FOOTER - FIXED AT BOTTOM
    drawer.addView(View(this).apply {
        setBackgroundColor(Color.rgb(35, 53, 72))
    }, LinearLayout.LayoutParams(-1, dp(1)))

    val account = FirebaseAuth.getInstance().currentUser

    val footer = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(8), dp(14), dp(8), dp(4))
    }

    footer.addView(TextView(this).apply {
        text = "SIGNED IN ACCOUNT"
        textSize = 9f
        letterSpacing = 0.13f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setTextColor(Color.rgb(105, 151, 179))
    })

    footer.addView(TextView(this).apply {
        text = account?.email ?: "Google account"
        textSize = 11f
        setTextColor(Color.rgb(222, 232, 242))
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(0, dp(7), 0, 0)
    })

    drawer.addView(
        footer,
        LinearLayout.LayoutParams(-1, dp(65))
    )
}

private fun addDrawerItem(
    parent: LinearLayout,
    icon: String,
    label: String,
    action: () -> Unit
) {
    val item = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), 0, dp(8), 0)

        background = GradientDrawable().apply {
            setColor(Color.TRANSPARENT)
            cornerRadius = dp(8).toFloat()
        }

        isClickable = true
        isFocusable = true

        setOnClickListener {
            action()
        }
    }

    parent.addView(
        item,
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(50)
        )
    )

    item.addView(TextView(this).apply {
        text = icon
        textSize = 19f
        gravity = Gravity.CENTER
        setTextColor(Color.rgb(125, 174, 195))
    }, LinearLayout.LayoutParams(dp(34), dp(48)))

    item.addView(TextView(this).apply {
        text = label
        textSize = 13f
        typeface = android.graphics.Typeface.create(
            "sans-serif",
            android.graphics.Typeface.NORMAL
        )
        setTextColor(Color.rgb(222, 231, 240))
        setPadding(dp(10), 0, 0, 0)
    }, LinearLayout.LayoutParams(0, dp(48), 1f))

    item.addView(TextView(this).apply {
        text = "›"
        textSize = 20f
        gravity = Gravity.CENTER
        setTextColor(Color.rgb(90, 116, 140))
    }, LinearLayout.LayoutParams(dp(20), dp(48)))
}

    // SECTION TITLE
    fun addSectionTitle(title: String) {
        drawer.addView(TextView(this).apply {
            text = title
            textSize = 9f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.16f
            setTextColor(Color.rgb(110, 150, 195))
            setPadding(dp(8), dp(18), 0, dp(7))
        })
    }

    // DIVIDER
    fun addDrawerDivider() {
        drawer.addView(View(this).apply {
            setBackgroundColor(Color.rgb(35, 49, 78))
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(1)
        ).apply {
            topMargin = dp(10)
            bottomMargin = dp(4)
        })
    }

    // MAIN NAVIGATION
    addSectionTitle("WORKSPACE")

    addDrawerItem("⌂", "Home") {
        drawer.visibility = View.GONE
        navigate("Home")
    }

    addDrawerItem("◷", "History") {
        drawer.visibility = View.GONE
        navigate("History")
    }

    addDrawerItem("✦", "Shortcuts") {
        drawer.visibility = View.GONE
        navigate("Shortcuts")
    }

    addDrawerDivider()

    // AI TOOLS
    addSectionTitle("AI EXPERIENCE")

    addDrawerItem("▶", "AI YouTube Studio") {
        drawer.visibility = View.GONE
        startActivity(Intent(this, YouTubeStudioActivity::class.java))
    }

    addDrawerItem("♫", "Music") {
        drawer.visibility = View.GONE
        openUrl("https://music.youtube.com")
    }

    addDrawerItem("▦", "Apps") {
        drawer.visibility = View.GONE
        performAppsAction()
    }

    addDrawerItem("•••", "More Apps") {
        drawer.visibility = View.GONE
        performAppsAction()
    }

    addDrawerDivider()

    // PERSONAL SPACE
    addSectionTitle("PERSONAL SPACE")

    addDrawerItem("+", "New Conversation") {
        createNewConversation()
        aurixUi.conversationBox.removeAllViews()

        val welcome = "Hello boss! Nayi conversation shuru karein?"
        aurixUi.addAurixMessage(welcome)
        saveConversationMessage("AURIX", welcome)

        drawer.visibility = View.GONE
        navigate("Home")
    }

    addDrawerItem("⚙", "Settings") {
        drawer.visibility = View.GONE
        navigate("Settings")
    }

    // FLEXIBLE SPACE
    drawer.addView(
        View(this),
        LinearLayout.LayoutParams(1, 0, 1f)
    )

    // ACCOUNT FOOTER
    val account = FirebaseAuth.getInstance().currentUser

    val footer = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(12), dp(12), dp(12))

        background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(
                Color.rgb(17, 32, 59),
                Color.rgb(29, 22, 55)
            )
        ).apply {
            cornerRadius = dp(14).toFloat()
            setStroke(dp(1), Color.rgb(43, 65, 100))
        }
    }

    footer.addView(TextView(this).apply {
        text = "SIGNED IN ACCOUNT"
        textSize = 8f
        letterSpacing = 0.14f
        setTextColor(Color.rgb(105, 195, 255))
    })

    footer.addView(TextView(this).apply {
        text = account?.email ?: "Google account"
        textSize = 10f
        setTextColor(Color.WHITE)
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(0, dp(6), 0, 0)
    })

    drawer.addView(
        footer,
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(66)
        )
    )
}

private fun addDrawerItem(
    icon: String,
    label: String,
    action: () -> Unit
) {
    val item = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(5), dp(3), dp(9), dp(3))

        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
        }

        setOnClickListener {
            action()
        }
    }

    drawer.addView(
        item,
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(50)
        ).apply {
            bottomMargin = dp(3)
        }
    )

    val iconBox = TextView(this).apply {
        text = icon
        textSize = 19f
        gravity = Gravity.CENTER
        setTextColor(Color.rgb(90, 205, 255))

        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                Color.rgb(20, 48, 83),
                Color.rgb(35, 34, 78)
            )
        ).apply {
            cornerRadius = dp(11).toFloat()
            setStroke(dp(1), Color.rgb(47, 78, 120))
        }
    }

    item.addView(
        iconBox,
        LinearLayout.LayoutParams(dp(42), dp(42))
    )

    item.addView(TextView(this).apply {
        text = label
        textSize = 12f
        setTextColor(Color.WHITE)
        setPadding(dp(13), 0, 0, 0)
    }, LinearLayout.LayoutParams(0, dp(46), 1f))

    item.addView(TextView(this).apply {
        text = "›"
        textSize = 22f
        gravity = Gravity.CENTER
        setTextColor(Color.rgb(90, 120, 165))
    }, LinearLayout.LayoutParams(dp(22), dp(42)))
}


    private fun performAppsAction() {
        try { startActivity(Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }) } catch (_: Exception) {}
    }

    private fun showMoreApps() {
        val overlay=createPageOverlay("MORE APPS"); val content=overlay.second
        addSectionTitle(content,"AURIX APP LAUNCHER")
        addShortcut(content,"▶","YOUTUBE","Open YouTube"){openUrl("https://www.youtube.com")}
        addShortcut(content,"⌕","GOOGLE","Open Google Search"){openUrl("https://www.google.com")}
        addShortcut(content,"♫","YOUTUBE MUSIC","Open YouTube Music"){openUrl("https://music.youtube.com")}
        addShortcut(content,"☁","WEATHER","Open current weather"){openUrl("https://www.google.com/search?q=weather")}
        addShortcut(content,"▦","INSTALLED APPS","Open Android app launcher"){performAppsAction()}
        addShortcut(content,"⚙","SETTINGS","Open AURIX settings"){navigate("Settings")}
    }

    private fun addMessageCard(parent: LinearLayout,name:String,message:String,aurix:Boolean) {
        val box=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(12),dp(16),dp(12))
            background=roundedBackground(if(aurix)Color.argb(35,75,150,255)else Color.argb(25,150,70,240),if(aurix)Color.rgb(45,145,230)else Color.rgb(110,70,200))
        }
        box.addView(TextView(this).apply { text=name;textSize=9f;setTextColor(if(aurix)cyan else Color.rgb(145,80,245)) },LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(22)))
        box.addView(TextView(this).apply { text=message;textSize=14f;setTextColor(white) },LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT))
        parent.addView(box,LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT).apply{setMargins(0,dp(4),0,dp(4))})
    }

    private fun addSectionTitle(parent:LinearLayout,text:String) {
        parent.addView(TextView(this).apply { this.text=text;textSize=9f;setTextColor(muted);setPadding(0,dp(4),0,dp(4)) },LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(30)).apply{topMargin=dp(15)})
    }

    private fun openUrl(url:String) {
        try { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url))) } catch (_:Exception) {}
    }

    fun goToHomeScreen() {
        try { startActivity(Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME);addCategory(Intent.CATEGORY_DEFAULT) }) } catch (_:Exception) {}
    }

    private fun registerAurixReceiver() {
        val filter=IntentFilter(AurixService.ACTION_EVENT)
        if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.TIRAMISU) registerReceiver(aurixReceiver,filter,Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(aurixReceiver,filter)
    }

    override fun onResume() {
        super.onResume()
        if(!::aurixUi.isInitialized)return
        if(AurixService.isRunning){active=true;aurixUi.setListeningState()}
        else {active=false;aurixUi.setReadyState()}
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if(::drawer.isInitialized&&drawer.visibility==View.VISIBLE){drawer.visibility=View.GONE;return}
        root.findViewWithTag<View>("AURIX_PAGE")?.let{root.removeView(it);currentPage="Home";return}
        super.onBackPressed()
    }

    override fun onDestroy() {
        try{unregisterReceiver(aurixReceiver)}catch(_:Exception){}
        try{unregisterReceiver(homeReceiver)}catch(_:Exception){}
        super.onDestroy()
    }

    private fun dp(value:Int):Int=(value*resources.displayMetrics.density).toInt()

    private fun roundedBackground(fill:Int,stroke:Int):GradientDrawable=GradientDrawable().apply{
        cornerRadius=dp(18).toFloat();setColor(fill);setStroke(dp(1),stroke)
    }
}
