package com.personal.borzoalert

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import java.util.Locale
import java.util.concurrent.Executors
import java.util.regex.Pattern

class BorzoAlertService : AccessibilityService() {

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastAlertTime = 0L
    private var lastSignature = ""
    private val addrCache = mutableMapOf<String, Boolean>()

    private val foodWords = listOf(
        "zomato", "swiggy", "eatclub", "domino", "mcdonald", "burger king",
        "kfc", "pizza hut", "restaurant", "biryani", "food", "kitchen",
        "cafe", "bakery", "eats", "dining", "thali", "shawarma", "momos"
    )

    private val stations = listOf(
        Pair(18.9322, 72.8264), Pair(18.9437, 72.8238), Pair(18.9518, 72.8184),
        Pair(18.9633, 72.8160), Pair(18.9696, 72.8193), Pair(18.9827, 72.8190),
        Pair(18.9961, 72.8302), Pair(19.0074, 72.8358), Pair(19.0185, 72.8432),
        Pair(19.0284, 72.8467), Pair(19.0402, 72.8464), Pair(19.0544, 72.8402),
        Pair(19.0686, 72.8398), Pair(19.0815, 72.8417), Pair(19.0996, 72.8446),
        Pair(19.1197, 72.8464), Pair(19.1364, 72.8496), Pair(19.1551, 72.8491),
        Pair(19.1646, 72.8493), Pair(19.1866, 72.8486), Pair(19.2045, 72.8517),
        Pair(19.2291, 72.8573), Pair(19.2494, 72.8596), Pair(19.2813, 72.8562),
        Pair(19.3114, 72.8526), Pair(19.3484, 72.8519), Pair(19.3802, 72.8397),
        Pair(19.4154, 72.8213), Pair(19.4559, 72.8120), Pair(18.9402, 72.8355),
        Pair(18.9766, 72.8331), Pair(18.9926, 72.8375), Pair(19.0213, 72.8424),
        Pair(19.0468, 72.8633), Pair(19.0658, 72.8794), Pair(19.0868, 72.9082),
        Pair(19.0995, 72.9165), Pair(19.1114, 72.9280), Pair(19.1253, 72.9317),
        Pair(19.1422, 72.9377), Pair(19.1611, 72.9386), Pair(19.1726, 72.9565),
        Pair(19.1860, 72.9759), Pair(19.2183, 73.0867), Pair(19.2354, 73.1305),
        Pair(19.0522, 72.8998), Pair(19.0626, 72.9012), Pair(19.0485, 72.9114),
        Pair(19.0645, 72.9968), Pair(19.0771, 72.9986), Pair(19.0330, 73.0181),
        Pair(19.0222, 73.0389), Pair(18.9902, 73.1206), Pair(19.1301, 72.8213),
        Pair(19.1287, 72.8306), Pair(19.1206, 72.8482), Pair(19.1155, 72.8551),
        Pair(19.1121, 72.8655), Pair(19.1086, 72.8794), Pair(19.1032, 72.8916),
        Pair(19.0960, 72.9022), Pair(19.2504, 72.8647), Pair(19.2385, 72.8652),
        Pair(19.2256, 72.8661), Pair(19.2089, 72.8685), Pair(19.1932, 72.8679),
        Pair(19.1764, 72.8625), Pair(19.1583, 72.8558), Pair(19.1388, 72.8548),
        Pair(19.1150, 72.8540), Pair(19.2361, 72.8452), Pair(19.2223, 72.8415),
        Pair(19.2067, 72.8371), Pair(19.1912, 72.8339), Pair(19.1745, 72.8351),
        Pair(19.1565, 72.8359), Pair(19.1398, 72.8335), Pair(19.2591, 72.8682),
        Pair(19.2683, 72.8698), Pair(19.2775, 72.8689), Pair(19.2868, 72.8665),
        Pair(19.2952, 72.8615), Pair(19.3025, 72.8562), Pair(19.3088, 72.8522)
    )

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val prefs = getSharedPreferences("BorzoPrefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("is_enabled", false)) return

        val root = rootInActiveWindow ?: return
        val pkg = root.packageName?.toString() ?: ""
        if (!pkg.contains("borzo", true) && !pkg.contains("wefast", true)) return
        if (System.currentTimeMillis() - lastAlertTime < 5000) return

        val texts = mutableListOf<String>()
        collectTexts(root, texts)
        val lower = texts.joinToString("\n").lowercase()
        if (!lower.contains("available") || !lower.contains("online")) return

        scanCards(root)
    }

    private fun scanCards(root: AccessibilityNodeInfo) {
        val pPat = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*km from you", Pattern.CASE_INSENSITIVE)
        val wPat = Pattern.compile("(?:up to\\s*)?(\\d+(?:\\.\\d+)?)\\s*kg", Pattern.CASE_INSENSITIVE)

        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null) return
            val texts = mutableListOf<String>()
            collectTexts(node, texts)
            val lower = texts.joinToString(" | ").lowercase()

            if (lower.contains("km from you") && lower.contains("km from previous address") &&
                !lower.contains("balance is too low") && texts.size in 5..18) {

                val pm = pPat.matcher(lower)
                val wm = wPat.matcher(lower)
                if (pm.find() && wm.find()) {
                    val pKm = pm.group(1)?.toDoubleOrNull() ?: 99.0
                    val wKg = wm.group(1)?.toDoubleOrNull() ?: 99.0
                    val hasFood = foodWords.any { lower.contains(it) }

                    if (pKm <= 1.5 && wKg <= 1.0 && !hasFood) {
                        val drop = extractDrop(texts)
                        val sig = "$pKm|$drop"
                        if (sig == lastSignature) return

                        executor.execute {
                            if (isNearStation(drop)) {
                                mainHandler.post {
                                    lastAlertTime = System.currentTimeMillis()
                                    lastSignature = sig
                                    playAlert("Match: ${pKm}km | ${wKg}kg")
                                }
                            }
                        }
                        return
                    }
                }
            }
            for (i in 0 until node.childCount) walk(node.getChild(i))
        }
        walk(root)
    }

    private fun isNearStation(raw: String): Boolean {
        val clean = raw.replace("*", "").trim()
        if (clean.length < 5) return false
        addrCache[clean]?.let { return it }
        return try {
            @Suppress("DEPRECATION")
            val res = Geocoder(this, Locale.getDefault()).getFromLocationName("$clean, Maharashtra, India", 1)
            if (!res.isNullOrEmpty()) {
                val dist = FloatArray(1)
                val ok = stations.any { (lat, lon) ->
                    Location.distanceBetween(res[0].latitude, res[0].longitude, lat, lon, dist)
                    dist[0] <= 2500f
                }
                addrCache[clean] = ok
                ok
            } else false
        } catch (_: Exception) { false }
    }

    private fun playAlert(msg: String) {
        Toast.makeText(this, "🔔 $msg", Toast.LENGTH_LONG).show()
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val r = RingtoneManager.getRingtone(applicationContext, uri)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                r.audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
            }
            r.play()
            mainHandler.postDelayed({ if (r.isPlaying) r.stop() }, 2500)
        } catch (_: Exception) {}

        try {
            val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION") getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(1000, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION") v.vibrate(1000)
            }
        } catch (_: Exception) {}
    }

    private fun extractDrop(texts: List<String>): String {
        for (i in texts.indices) {
            if (texts[i].contains("km from previous address", true)) {
                if (i > 0 && texts[i - 1].length > 6) return texts[i - 1]
                if (i + 1 < texts.size && texts[i + 1].length > 6) return texts[i + 1]
            }
        }
        return ""
    }

    private fun collectTexts(node: AccessibilityNodeInfo?, list: MutableList<String>) {
        if (node == null) return
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { list.add(it) }
        for (i in 0 until node.childCount) collectTexts(node.getChild(i), list)
    }

    override fun onInterrupt() {}
}

