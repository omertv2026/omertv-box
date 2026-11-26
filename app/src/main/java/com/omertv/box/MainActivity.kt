package com.omertv.box

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var player: ExoPlayer
    private lateinit var playerView: PlayerView
    private lateinit var playerContainer: FrameLayout
    private lateinit var channelListView: ListView
    private lateinit var numberOverlay: TextView
    private lateinit var statusText: TextView

    private val executor = Executors.newSingleThreadExecutor()
    private val allChannels = mutableListOf<TvChannel>()
    private val visibleChannels = mutableListOf<TvChannel>()
    private val playlists = mutableListOf<PlaylistSource>()

    private var currentTab = "FAVORITES" // FAVORITES, ALL, CATEGORIES
    private var selectedCategory: String? = null
    private var currentPlayingChannel: TvChannel? = null
    private var isFullScreen = false

    private var numberBuffer = ""
    private val numberHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val clearNumberRunnable = Runnable {
        val num = numberBuffer.toIntOrNull()
        numberBuffer = ""
        numberOverlay.visibility = View.GONE
        if (num != null) {
            jumpToChannelNumber(num)
        }
    }

    private val prefs by lazy { getSharedPreferences("omertv_box_prefs", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        player = ExoPlayer.Builder(this).build()
        loadSavedData()
        buildUi()
        refreshChannelList()

        if (allChannels.isEmpty()) {
            seedSampleChannels()
            refreshChannelList()
        }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#101216"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Üst Sekme ve Ayarlar Çubuğu (Kumanda & Fare dostu)
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#181B22"))
            setPadding(12, 10, 12, 10)
        }

        fun makeTabBtn(label: String, tabKey: String): Button = Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#252A34"))
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener {
                currentTab = tabKey
                selectedCategory = null
                refreshChannelList()
            }
        }

        val btnFav = makeTabBtn("Favoriler", "FAVORITES")
        val btnAll = makeTabBtn("Tüm Kanallar", "ALL")
        val btnCat = makeTabBtn("Kategoriler", "CATEGORIES")
        val btnHideNonFav = Button(this).apply {
            text = "Fav Dışı Gizle"
            setTextColor(Color.YELLOW)
            setBackgroundColor(Color.parseColor("#252A34"))
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener { hideNonFavorites() }
        }
        val btnSettings = Button(this).apply {
            text = "Ayarlar"
            setTextColor(Color.CYAN)
            setBackgroundColor(Color.parseColor("#252A34"))
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener { showSettingsDialog() }
        }

        val barParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            setMargins(4, 0, 4, 0)
        }
        topBar.addView(btnFav, barParams)
        topBar.addView(btnAll, barParams)
        topBar.addView(btnCat, barParams)
        topBar.addView(btnHideNonFav, barParams)
        topBar.addView(btnSettings, barParams)

        statusText = TextView(this).apply {
            text = "Omer TV Hazır"
            setTextColor(Color.LTGRAY)
            textSize = 13f
            setPadding(16, 4, 16, 4)
        }

        // Orta Alan: Sol Kanal Listesi + Sağ Oynatıcı
        val contentRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        channelListView = ListView(this).apply {
            setBackgroundColor(Color.parseColor("#14171E"))
            dividerHeight = 1
            isFocusable = true
            isFocusableInTouchMode = true
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.42f)
        }

        playerContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            isFocusable = true
            isFocusableInTouchMode = true
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.58f)
            // Tek tıkla tam ekran
            setOnClickListener { toggleFullScreen() }
        }

        playerView = PlayerView(this).apply {
            player = this@MainActivity.player
            useController = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnClickListener { toggleFullScreen() }
        }

        numberOverlay = TextView(this).apply {
            textSize = 36f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#AA000000"))
            setPadding(24, 12, 24, 12)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = android.view.Gravity.TOP or android.view.Gravity.END
                setMargins(20, 20, 20, 20)
            }
        }

        playerContainer.addView(playerView)
        playerContainer.addView(numberOverlay)

        contentRow.addView(channelListView)
        contentRow.addView(playerContainer)

        root.addView(topBar)
        root.addView(statusText)
        root.addView(contentRow)

        setContentView(root)
    }

    private fun toggleFullScreen() {
        isFullScreen = !isFullScreen
        val listParams = channelListView.layoutParams as LinearLayout.LayoutParams
        val playerParams = playerContainer.layoutParams as LinearLayout.LayoutParams
        if (isFullScreen) {
            listParams.weight = 0f
            listParams.width = 0
            playerParams.weight = 1f
        } else {
            listParams.width = 0
            listParams.weight = 0.42f
            playerParams.weight = 0.58f
        }
        channelListView.visibility = if (isFullScreen) View.GONE else View.VISIBLE
        channelListView.layoutParams = listParams
        playerContainer.layoutParams = playerParams
    }

    private fun refreshChannelList() {
        visibleChannels.clear()
        when (currentTab) {
            "FAVORITES" -> visibleChannels.addAll(allChannels.filter { it.isFavorite })
            "CATEGORIES" -> {
                if (selectedCategory == null) {
                    val cats = allChannels.map { it.category }.distinct().sorted()
                    val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, cats)
                    channelListView.adapter = adapter
                    channelListView.setOnItemClickListener { _, _, position, _ ->
                        selectedCategory = cats[position]
                        refreshChannelList()
                    }
                    statusText.text = "Kategoriler (${cats.size})"
                    return
                } else {
                    visibleChannels.addAll(allChannels.filter { it.category == selectedCategory })
                }
            }
            else -> visibleChannels.addAll(allChannels)
        }

        val adapter = object : BaseAdapter() {
            override fun getCount(): Int = visibleChannels.size
            override fun getItem(position: Int): Any = visibleChannels[position]
            override fun getItemId(position: Int): Long = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val ch = visibleChannels[position]
                val row = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(16, 14, 16, 14)
                    setBackgroundColor(
                        if (ch == currentPlayingChannel) Color.parseColor("#263248")
                        else Color.parseColor("#14171E")
                    )
                }

                // Sol: Kanal Numarası + Adı
                val tvLeft = TextView(this@MainActivity).apply {
                    text = "${ch.number}  ${ch.name}"
                    setTextColor(Color.WHITE)
                    textSize = 15f
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }

                // Sağ: Favori Yıldızı
                val tvStar = TextView(this@MainActivity).apply {
                    text = if (ch.isFavorite) "★" else "☆"
                    setTextColor(if (ch.isFavorite) Color.parseColor("#FFD54F") else Color.GRAY)
                    textSize = 20f
                    setPadding(12, 0, 4, 0)
                    isFocusable = true
                    isFocusableInTouchMode = true
                    setOnClickListener {
                        toggleFavorite(ch)
                    }
                }

                row.addView(tvLeft)
                row.addView(tvStar)
                return row
            }
        }

        channelListView.adapter = adapter
        channelListView.setOnItemClickListener { _, _, position, _ ->
            if (position in visibleChannels.indices) {
                playChannel(visibleChannels[position])
            }
        }
        statusText.text = "Kanal sayısı: ${visibleChannels.size}"
    }

    private fun toggleFavorite(channel: TvChannel) {
        val idx = allChannels.indexOfFirst { it.number == channel.number && it.url == channel.url }
        if (idx != -1) {
            allChannels[idx] = allChannels[idx].copy(isFavorite = !allChannels[idx].isFavorite)
            saveChannels()
            refreshChannelList()
        }
    }

    private fun hideNonFavorites() {
        AlertDialog.Builder(this)
            .setTitle("Favoride Olmayanları Gizle")
            .setMessage("Favori olarak işaretlenmemiş kanallar listeden kaldırılsın mı?")
            .setPositiveButton("Evet") { _, _ ->
                allChannels.removeAll { !it.isFavorite }
                reassignNumbers()
                saveChannels()
                refreshChannelList()
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun reassignNumbers() {
        allChannels.sortBy { it.number }
        for (i in allChannels.indices) {
            allChannels[i] = allChannels[i].copy(number = i + 1)
        }
    }

    private fun playChannel(channel: TvChannel) {
        currentPlayingChannel = channel
        statusText.text = "Oynatılıyor: ${channel.number} - ${channel.name}"
        player.setMediaItem(MediaItem.fromUri(channel.url))
        player.prepare()
        player.playWhenReady = true
        refreshChannelList()
    }

    private fun jumpToChannelNumber(number: Int) {
        val target = allChannels.find { it.number == number }
            ?: visibleChannels.getOrNull(number - 1)
        if (target != null) {
            playChannel(target)
        } else {
            Toast.makeText(this, "Kanal $number bulunamadı", Toast.LENGTH_SHORT).show()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val digit = when (event.keyCode) {
                KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> "0"
                KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_NUMPAD_1 -> "1"
                KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_NUMPAD_2 -> "2"
                KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_NUMPAD_3 -> "3"
                KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_NUMPAD_4 -> "4"
                KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_NUMPAD_5 -> "5"
                KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_NUMPAD_6 -> "6"
                KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_NUMPAD_7 -> "7"
                KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_NUMPAD_8 -> "8"
                KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_NUMPAD_9 -> "9"
                else -> null
            }
            if (digit != null && numberBuffer.length < 4) {
                numberBuffer += digit
                numberOverlay.text = numberBuffer
                numberOverlay.visibility = View.VISIBLE
                numberHandler.removeCallbacks(clearNumberRunnable)
                numberHandler.postDelayed(clearNumberRunnable, 1200)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun showSettingsDialog() {
        val options = arrayOf(
            "M3U Liste Ekle",
            "Xtream Ekle",
            "MAG Portal Ekle",
            "Tekli M3U Kanal Ekle",
            "Kayıtlı Kaynakları Düzenle / Sil"
        )
        AlertDialog.Builder(this)
            .setTitle("Omer TV Ayarlar")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showAddSourceDialog(PlaylistType.M3U)
                    1 -> showAddSourceDialog(PlaylistType.XTREAM)
                    2 -> showAddSourceDialog(PlaylistType.MAG)
                    3 -> showAddSingleChannelDialog()
                    4 -> showManageSourcesDialog()
                }
            }
            .show()
    }

    private fun showAddSourceDialog(type: PlaylistType) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 8)
        }
        val etName = EditText(this).apply { hint = "Liste Adı (ör. Ana Liste)" }
        val etUrl = EditText(this).apply {
            hint = when (type) {
                PlaylistType.M3U -> "M3U URL"
                PlaylistType.XTREAM -> "Host URL (ör. http://ornek.com:8080)"
                PlaylistType.MAG -> "Portal URL (ör. http://ornek.com/c/)"
                PlaylistType.SINGLE -> "Kanal URL"
            }
        }
        val etUser = EditText(this).apply {
            hint = "Kullanıcı Adı"
            visibility = if (type == PlaylistType.XTREAM) View.VISIBLE else View.GONE
        }
        val etPass = EditText(this).apply {
            hint = "Şifre"
            visibility = if (type == PlaylistType.XTREAM) View.VISIBLE else View.GONE
        }
        val etMac = EditText(this).apply {
            hint = "MAC Adresi (00:1A:79:...)"
            visibility = if (type == PlaylistType.MAG) View.VISIBLE else View.GONE
        }

        container.addView(etName)
        container.addView(etUrl)
        container.addView(etUser)
        container.addView(etPass)
        container.addView(etMac)

        AlertDialog.Builder(this)
            .setTitle("$type Ekle")
            .setView(container)
            .setPositiveButton("Kaydet ve Yükle") { _, _ ->
                val src = PlaylistSource(
                    id = UUID.randomUUID().toString(),
                    name = etName.text.toString().trim().ifEmpty { type.name },
                    type = type,
                    urlOrHost = etUrl.text.toString().trim(),
                    username = etUser.text.toString().trim(),
                    password = etPass.text.toString().trim(),
                    macAddress = etMac.text.toString().trim()
                )
                playlists.add(src)
                savePlaylists()
                loadPlaylistSource(src)
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showAddSingleChannelDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 8)
        }
        val etName = EditText(this).apply { hint = "Kanal Adı" }
        val etUrl = EditText(this).apply { hint = "Yayın URL (.m3u8 / .ts / .mp4)" }
        val etCat = EditText(this).apply { hint = "Kategori (ör. Genel)" }

        container.addView(etName)
        container.addView(etUrl)
        container.addView(etCat)

        AlertDialog.Builder(this)
            .setTitle("Tekli M3U Kanal Ekle")
            .setView(container)
            .setPositiveButton("Ekle") { _, _ ->
                val name = etName.text.toString().trim()
                val url = etUrl.text.toString().trim()
                val cat = etCat.text.toString().trim().ifEmpty { "Genel" }
                if (name.isNotEmpty() && url.isNotEmpty()) {
                    val nextNum = (allChannels.maxOfOrNull { it.number } ?: 0) + 1
                    allChannels.add(TvChannel(nextNum, name, url, cat, isFavorite = true))
                    saveChannels()
                    refreshChannelList()
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showManageSourcesDialog() {
        if (playlists.isEmpty()) {
            Toast.makeText(this, "Kayıtlı kaynak yok", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = playlists.map { "[${it.type}] ${it.name}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Kaynak Düzenle / Sil")
            .setItems(labels) { _, idx ->
                val target = playlists[idx]
                AlertDialog.Builder(this)
                    .setTitle(target.name)
                    .setItems(arrayOf("Düzenle", "Sil")) { _, action ->
                        if (action == 0) {
                            playlists.removeAt(idx)
                            showAddSourceDialog(target.type)
                        } else {
                            playlists.removeAt(idx)
                            savePlaylists()
                            Toast.makeText(this, "Kaynak silindi", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .show()
            }
            .show()
    }

    private fun loadPlaylistSource(source: PlaylistSource) {
        statusText.text = "${source.name} yükleniyor..."
        executor.execute {
            try {
                val targetUrl = when (source.type) {
                    PlaylistType.M3U -> source.urlOrHost
                    PlaylistType.XTREAM -> {
                        val base = source.urlOrHost.trimEnd('/')
                        val u = URLEncoder.encode(source.username, "UTF-8")
                        val p = URLEncoder.encode(source.password, "UTF-8")
                        "$base/get.php?username=$u&password=$p&type=m3u_plus&output=ts"
                    }
                    PlaylistType.MAG -> {
                        val base = source.urlOrHost.trimEnd('/')
                        val mac = URLEncoder.encode(source.macAddress, "UTF-8")
                        "$base/portal.php?type=itv&action=get_all_channels&Mac=$mac"
                    }
                    PlaylistType.SINGLE -> source.urlOrHost
                }

                val parsed = fetchAndParseM3u(targetUrl, source.type.name)
                runOnUiThread {
                    var nextNum = (allChannels.maxOfOrNull { it.number } ?: 0) + 1
                    for (item in parsed) {
                        allChannels.add(item.copy(number = nextNum++))
                    }
                    saveChannels()
                    refreshChannelList()
                    statusText.text = "${parsed.size} kanal eklendi"
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusText.text = "Yükleme hatası: ${e.message}"
                }
            }
        }
    }

    private fun fetchAndParseM3u(urlStr: String, defaultCategory: String): List<TvChannel> {
        val result = mutableListOf<TvChannel>()
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
        }
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()

        var currentTitle = ""
        var currentGroup = defaultCategory
        var num = 1

        for (rawLine in text.lines()) {
            val line = rawLine.trim()
            if (line.startsWith("#EXTINF:")) {
                val groupMatch = Regex("""group-title="([^"]*)"""").find(line)
                currentGroup = groupMatch?.groupValues?.get(1)?.ifEmpty { defaultCategory } ?: defaultCategory
                currentTitle = line.substringAfterLast(",").trim().ifEmpty { "Kanal $num" }
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                result.add(
                    TvChannel(
                        number = num++,
                        name = currentTitle.ifEmpty { "Kanal ${num - 1}" },
                        url = line,
                        category = currentGroup,
                        isFavorite = false
                    )
                )
                currentTitle = ""
                currentGroup = defaultCategory
            }
        }
        return result
    }

    private fun seedSampleChannels() {
        allChannels.addAll(
            listOf(
                TvChannel(1, "Örnek Haber HD", "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8", "Haber", true),
                TvChannel(2, "Örnek Spor", "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8", "Spor", true),
                TvChannel(3, "Örnek Belgesel", "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8", "Belgesel", false)
            )
        )
        saveChannels()
    }

    private fun saveChannels() {
        val arr = JSONArray()
        for (ch in allChannels) {
            arr.put(JSONObject().apply {
                put("number", ch.number)
                put("name", ch.name)
                put("url", ch.url)
                put("category", ch.category)
                put("isFavorite", ch.isFavorite)
            })
        }
        prefs.edit().putString("channels_json", arr.toString()).apply()
    }

    private fun loadSavedData() {
        allChannels.clear()
        val chJson = prefs.getString("channels_json", null)
        if (chJson != null) {
            val arr = JSONArray(chJson)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                allChannels.add(
                    TvChannel(
                        number = obj.optInt("number", i + 1),
                        name = obj.optString("name", "Kanal"),
                        url = obj.optString("url", ""),
                        category = obj.optString("category", "Genel"),
                        isFavorite = obj.optBoolean("isFavorite", false)
                    )
                )
            }
        }

        playlists.clear()
        val plJson = prefs.getString("playlists_json", null)
        if (plJson != null) {
            val arr = JSONArray(plJson)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                playlists.add(
                    PlaylistSource(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        name = obj.optString("name", "Liste"),
                        type = runCatching { PlaylistType.valueOf(obj.optString("type")) }.getOrDefault(PlaylistType.M3U),
                        urlOrHost = obj.optString("urlOrHost", ""),
                        username = obj.optString("username", ""),
                        password = obj.optString("password", ""),
                        macAddress = obj.optString("macAddress", "")
                    )
                )
            }
        }
    }

    private fun savePlaylists() {
        val arr = JSONArray()
        for (p in playlists) {
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("type", p.type.name)
                put("urlOrHost", p.urlOrHost)
                put("username", p.username)
                put("password", p.password)
                put("macAddress", p.macAddress)
            })
        }
        prefs.edit().putString("playlists_json", arr.toString()).apply()
    }

    override fun onDestroy() {
        super.onDestroy()
        numberHandler.removeCallbacks(clearNumberRunnable)
        player.release()
        executor.shutdown()
    }
}
