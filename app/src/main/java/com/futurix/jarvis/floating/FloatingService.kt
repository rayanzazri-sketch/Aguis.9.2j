package com.futurix.jarvis.floating

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.*
import android.widget.*
import com.futurix.jarvis.Graph
import com.futurix.jarvis.core.ChatMsg
import com.futurix.jarvis.data.*
import kotlinx.coroutines.*
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

/** Overlay bubble + compact chat window sharing the app's provider, conversations DB and project context. */
class FloatingService : Service() {
    companion object { const val ACTION_STOP = "com.futurix.jarvis.FLOATING_STOP" }
    private lateinit var wm: WindowManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val prefs by lazy { getSharedPreferences("floating", MODE_PRIVATE) }
    private var bubble: View? = null; private var panel: View? = null
    private var job: Job? = null; private var recognizer: SpeechRecognizer? = null; private var tts: TextToSpeech? = null
    private var lang: Locale = Locale.ENGLISH
    private lateinit var out: TextView; private lateinit var status: TextView; private lateinit var input: EditText
    private lateinit var sendBtn: Button; private lateinit var speakBox: CheckBox; private lateinit var agentBox: CheckBox; private lateinit var scroll: ScrollView
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val OV = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    override fun onBind(i: Intent?): IBinder? = null
    override fun onCreate() { super.onCreate(); wm = getSystemService(WINDOW_SERVICE) as WindowManager; tts = TextToSpeech(this) { } }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == ACTION_STOP) { Graph.agent.cancelAll(); job?.cancel(); tts?.stop(); stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("floating", "Floating assistant", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, FloatingService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "floating").setSmallIcon(android.R.drawable.ic_dialog_info).setOngoing(true)
            .setContentTitle("JARVIS floating assistant is active")
            .addAction(Notification.Action.Builder(android.R.drawable.ic_delete, "Stop", stop).build()).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, n)
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY }
        if (bubble == null) showBubble()
        return START_NOT_STICKY
    }

    private fun showBubble() {
        val lp = WindowManager.LayoutParams(dp(56), dp(56), OV, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
            .apply { gravity = Gravity.TOP or Gravity.START; x = prefs.getInt("x", dp(8)); y = prefs.getInt("y", dp(200)) }
        val b = TextView(this).apply { text = "J"; gravity = Gravity.CENTER; textSize = 22f; setTextColor(Color.BLACK)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF22D3EE.toInt()) } }
        var dx = 0f; var dy = 0f; var sx = 0; var sy = 0; var moved = false
        b.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { dx = e.rawX; dy = e.rawY; sx = lp.x; sy = lp.y; moved = false; true }
                MotionEvent.ACTION_MOVE -> { val mx = e.rawX - dx; val my = e.rawY - dy
                    if (abs(mx) > 10 || abs(my) > 10) moved = true
                    lp.x = sx + mx.toInt(); lp.y = sy + my.toInt(); wm.updateViewLayout(v, lp); true }
                MotionEvent.ACTION_UP -> {
                    if (!moved) { if (panel != null) closePanel() else openPanel(lp.y) }
                    else { val w = resources.displayMetrics.widthPixels; lp.x = if (lp.x + dp(28) < w / 2) 0 else w - dp(56)
                        wm.updateViewLayout(v, lp); prefs.edit().putInt("x", lp.x).putInt("y", lp.y).apply() }
                    true }
                else -> false
            }
        }
        wm.addView(b, lp); bubble = b
    }

    private fun openPanel(y: Int) {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply { setColor(0xEE121A22.toInt()); cornerRadius = dp(16).toFloat() } }
        fun tv(t: String, size: Float = 13f) = TextView(this).apply { text = t; textSize = size; setTextColor(Color.WHITE) }
        root.addView(tv("JARVIS · ${Graph.providers.active().label}", 12f))
        out = tv(""); scroll = ScrollView(this).apply { addView(out) }; root.addView(scroll, LinearLayout.LayoutParams(-1, dp(180)))
        status = tv("", 11f); root.addView(status)
        input = EditText(this).apply { hint = "Message"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY); maxLines = 3 }
        sendBtn = Button(this).apply { text = "Send"; setOnClickListener {
            if (job?.isActive == true) { job?.cancel(); tts?.stop() } else { val t = input.text.toString(); input.setText(""); send(t) } } }
        root.addView(LinearLayout(this).apply { addView(input, LinearLayout.LayoutParams(0, -2, 1f)); addView(sendBtn) })
        speakBox = CheckBox(this).apply { text = "Speak"; setTextColor(Color.WHITE) }
        agentBox = CheckBox(this).apply { text = "Agent"; setTextColor(Color.WHITE) }
        val langBtn = Button(this).apply { text = "EN"; setOnClickListener {
            lang = if (lang == Locale.ENGLISH) Locale("ar") else Locale.ENGLISH; text = if (lang == Locale.ENGLISH) "EN" else "AR" } }
        root.addView(LinearLayout(this).apply {
            addView(Button(this@FloatingService).apply { text = "Mic"; setOnClickListener { listen() } }); addView(langBtn); addView(speakBox); addView(agentBox)
            addView(Button(this@FloatingService).apply { text = "Close"; setOnClickListener { closePanel() } }) })
        val lp = WindowManager.LayoutParams(dp(300), WindowManager.LayoutParams.WRAP_CONTENT, OV, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT)
            .apply { gravity = Gravity.TOP or Gravity.START; x = dp(8); this.y = (y + dp(64)).coerceAtMost(resources.displayMetrics.heightPixels / 2)
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE }
        wm.addView(root, lp); panel = root
    }
    private fun closePanel() { recognizer?.cancel(); panel?.let { wm.removeView(it) }; panel = null }

    private fun send(text: String) {
        if (job?.isActive == true || text.isBlank()) return
        out.append("\n\nYou: $text\n\n")
        if (agentBox.isChecked) {
            Graph.agent.start(text)
            out.append("JARVIS: Agent task started. Follow it in JARVIS > Agent Tasks. Approvals appear as a notification and inside the app; the Stop button in the notification cancels everything.")
            return
        }
        out.append("JARVIS: ")
        job = scope.launch {
            val dao = Graph.db.chat(); val provider = Graph.providers.active(); val now = System.currentTimeMillis()
            val convId = prefs.getString("conv", null) ?: UUID.randomUUID().toString().also {
                prefs.edit().putString("conv", it).apply(); dao.upsert(ConversationEntity(it, "Floating assistant", provider.id, updatedAt = now)) }
            dao.insert(MessageEntity(conversationId = convId, role = "user", content = text, createdAt = now))
            val hist = Graph.prepareHistory(dao.messagesOnce(convId).takeLast(20).map { ChatMsg(it.role, it.content) })
            val sb = StringBuilder(); sendBtn.text = "Stop"
            try { provider.generate(hist).collect { sb.append(it); out.append(it); scroll.fullScroll(View.FOCUS_DOWN) } }
            catch (e: CancellationException) { throw e } catch (e: Exception) { out.append("\n[Error: ${e.message}]") }
            finally { withContext(NonCancellable) {
                if (sb.isNotEmpty()) dao.insert(MessageEntity(conversationId = convId, role = "assistant", content = sb.toString(), createdAt = System.currentTimeMillis()))
                dao.touch(convId, System.currentTimeMillis()); sendBtn.text = "Send" } }
            if (speakBox.isChecked && sb.isNotEmpty()) { tts?.language = lang; tts?.speak(sb.toString(), TextToSpeech.QUEUE_FLUSH, null, "jarvis") }
        }
    }

    private fun listen() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { status.text = "Microphone permission missing: grant it in JARVIS > Settings"; return }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { status.text = "Speech recognition is not available on this device"; return }
        tts?.stop()
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also { recognizer = it }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) { status.text = "● Listening…" }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() { status.text = "Processing…" }
            override fun onError(e: Int) { status.text = "Speech error ($e)" }
            override fun onPartialResults(b: Bundle?) {}
            override fun onEvent(t: Int, b: Bundle?) {}
            override fun onResults(b: Bundle?) { status.text = ""
                b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { send(it) } }
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang.toLanguageTag()))
    }

    override fun onDestroy() {
        scope.cancel(); recognizer?.destroy(); tts?.shutdown()
        panel?.let { wm.removeView(it) }; bubble?.let { wm.removeView(it) }; super.onDestroy()
    }
}
