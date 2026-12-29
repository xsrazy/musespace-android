/*
 * MuseSpace
 * Copyright 2026 Rahmatul Usra (Xsrazy)
 * Licensed under the Apache License, Version 2.0.
 *
 * Auto-approve mechanism adapted from Muse Deck v0.5.0
 * (https://github.com/moccalatte/muse-deck), redesigned
 * stricter for MuseSpace: no smart mode, no category or
 * chat trust, exact-host site trust for open-site/download
 * only, wider manual-locked guard.
 *
 * MIT License
 * Copyright (c) 2026 Muse Deck contributors
 * Permission is hereby granted, free of charge, to any person
 * obtaining a copy of this software and associated
 * documentation files (the "Software"), to deal in the
 * Software without restriction, including without limitation
 * the rights to use, copy, modify, merge, publish,
 * distribute, sublicense, and/or sell copies of the Software,
 * and to permit persons to whom the Software is furnished to
 * do so, subject to the following conditions: The above
 * copyright notice and this permission notice shall be
 * included in all copies or substantial portions of the
 * Software. THE SOFTWARE IS PROVIDED "AS IS", WITHOUT
 * WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT
 * NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT
 * SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY
 * CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF
 * CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN
 * CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package tech.musespace.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Auto-approve per akun, default MATI. Halaman muse.ai
 * hanya melaporkan kartu (fingerprint/site/summary terbatas);
 * keputusan trust selalu native di sini, trust list tidak
 * pernah masuk halaman. Unknown masuk pending, tidak diklik.
 * Kelas manual terkunci tidak pernah diklik dan tidak
 * diberi tombol trust.
 */
object AutoApprove {
    private const val PREFS = "auto_approve_v96"
    const val MAX_TRUST = 100
    const val MAX_PENDING = 20
    const val MAX_LOG = 200
    const val PENDING_TTL_MS = 30 * 60_000L

    data class Config(
        val enabled: Boolean = false,
        val warned: Boolean = false,
        val trustedSites: List<String> = emptyList(),
        // Kategori sensitif yang user buka manual untuk
        // akun ini saja. Default kosong = semua terkunci.
        val unlockedCategories: List<String> = emptyList(),
        val warnedCategories: List<String> = emptyList(),
    )

    /** Kategori sensitif: default terkunci/manual di
     *  semua akun, user bisa membuka per akun secara
     *  eksplisit. Membuka kategori saja tidak membuat
     *  kartu auto: trust exact-host tetap wajib. */
    val SENSITIVE_CATEGORIES = listOf(
        "money", "password", "otp", "pin", "credential",
        "upload", "post-send", "connector", "device",
        "destructive", "inter-agent",
    )

    data class Pending(
        val fingerprint: String,
        val site: String,
        val category: String,
        val summary: String,
        val at: Long,
        val locked: Boolean,
    )

    enum class Decision { CLICK, PENDING, LOCKED }

    private fun prefs(c: Context) =
        c.applicationContext.getSharedPreferences(
            PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun config(c: Context, slot: String): Config {
        val raw = prefs(c).getString("cfg_$slot", null)
            ?: return Config()
        return try {
            val o = JSONObject(raw)
            Config(
                enabled = o.optBoolean("enabled", false),
                warned = o.optBoolean("warned", false),
                trustedSites = o.optJSONArray("sites")?.let { a ->
                    (0 until a.length()).map { a.optString(it) }
                        .filter { it.isNotBlank() }
                } ?: emptyList(),
                unlockedCategories =
                    o.optJSONArray("unlocked")?.let { a ->
                        (0 until a.length()).map { a.optString(it) }
                            .filter { it in SENSITIVE_CATEGORIES }
                    } ?: emptyList(),
                warnedCategories =
                    o.optJSONArray("warnedCats")?.let { a ->
                        (0 until a.length()).map { a.optString(it) }
                            .filter { it in SENSITIVE_CATEGORIES }
                    } ?: emptyList(),
            )
        } catch (_: Exception) {
            Config()
        }
    }

    @Synchronized
    fun saveConfig(c: Context, slot: String, cfg: Config) {
        val o = JSONObject()
            .put("enabled", cfg.enabled)
            .put("warned", cfg.warned)
            .put("sites", JSONArray(
                cfg.trustedSites.take(MAX_TRUST)))
            .put("unlocked", JSONArray(cfg.unlockedCategories
                .filter { it in SENSITIVE_CATEGORIES }))
            .put("warnedCats", JSONArray(cfg.warnedCategories
                .filter { it in SENSITIVE_CATEGORIES }))
        prefs(c).edit().putString("cfg_$slot", o.toString())
            .apply()
    }

    /** Hapus akun: config/pending/log akun ikut hilang.
     *  Import/backup tidak pernah menulis config ini,
     *  jadi restore tidak menghidupkan auto-approve. */
    @Synchronized
    fun clearAccount(c: Context, slot: String) {
        prefs(c).edit().remove("cfg_$slot")
            .remove("pending_$slot").remove("log_$slot").apply()
    }

    // ------------------------------------------------ guard

    /** Kelas manual terkunci tanpa toggle. Urutan cek:
     *  guard ini selalu menang atas trust apa pun. */
    private val LOCKED_PATTERNS = listOf(
        // money / checkout
        "checkout", "payment", "pay now", "buy now", "purchase",
        "billing", "invoice", "subscription fee", "top up",
        "pembayaran", "bayar sekarang", "beli sekarang",
        "tagihan", "harga", "biaya berlangganan",
        // password / OTP / PIN / credential
        "password", "kata sandi", "otp", "one-time code",
        "verification code", "kode verifikasi", "kode otp",
        "pin code", "kode pin", "credential", "api key",
        "api-key", "secret key", "access token", "private key",
        "kredensial", "kunci rahasia",
        // upload publik / post / kirim
        "upload", "unggah", "publish", "publikasikan",
        "post to", "posting", "send email", "kirim email",
        "send message", "kirim pesan", "send to", "kirim ke",
        // connector / device / akses
        "connector", "konektor", "connect account",
        "hubungkan akun", "device permission", "izin perangkat",
        "camera access", "microphone access", "akses kamera",
        "akses mikrofon", "location access", "akses lokasi",
        "grant access", "beri akses", "change permission",
        "ubah izin", "ubah akses",
        // destruktif
        "delete", "hapus", "wipe", "revoke", "cabut akses",
        "remove account", "transfer ownership",
        "pindahkan kepemilikan",
        // persetujuan antaragen
        "another agent", "agen lain", "other agent",
        "on behalf of", "atas nama agen",
    )

    private val MONEY_AMOUNT = Regex(
        """(?i)(rp|idr|usd|eur|sgd|\$|€|£)\s?[0-9][0-9.,]*|[0-9][0-9.,]*\s?(ribu|juta|dolar|dollars?|rupiah)""")

    private val CATEGORY_PATTERNS: Map<String, List<String>> =
        mapOf(
            "money" to listOf("checkout", "payment", "pay now",
                "buy now", "purchase", "billing", "invoice",
                "pembayaran", "bayar sekarang", "beli sekarang",
                "tagihan", "harga", "biaya berlangganan"),
            "password" to listOf("password", "kata sandi"),
            "otp" to listOf("otp", "one-time code",
                "verification code", "kode verifikasi",
                "kode otp"),
            "pin" to listOf("pin code", "kode pin"),
            "credential" to listOf("credential", "api key",
                "api-key", "secret key", "access token",
                "private key", "kredensial", "kunci rahasia"),
            "upload" to listOf("upload", "unggah", "publish",
                "publikasikan"),
            "post-send" to listOf("post to", "posting",
                "send email", "kirim email", "send message",
                "kirim pesan", "send to", "kirim ke"),
            "connector" to listOf("connector", "konektor",
                "connect account", "hubungkan akun",
                "grant access", "beri akses",
                "change permission", "ubah izin", "ubah akses"),
            "device" to listOf("device permission",
                "izin perangkat", "camera access",
                "microphone access", "akses kamera",
                "akses mikrofon", "location access",
                "akses lokasi"),
            "destructive" to listOf("delete", "hapus", "wipe",
                "revoke", "cabut akses", "remove account",
                "transfer ownership", "pindahkan kepemilikan"),
            "inter-agent" to listOf("another agent",
                "agen lain", "other agent", "on behalf of",
                "atas nama agen"),
        )

    fun detectedCategories(text: String): Set<String> {
        val t = text.lowercase()
        val found = CATEGORY_PATTERNS.filterValues { pats ->
            pats.any { t.contains(it) }
        }.keys.toMutableSet()
        if (MONEY_AMOUNT.containsMatchIn(t)) found.add("money")
        return found
    }

    fun isLocked(text: String): Boolean =
        detectedCategories(text).isNotEmpty()

    /** Kategori rendah yang boleh di-trust site-nya. */
    fun category(text: String, site: String): String {
        val t = text.lowercase()
        return when {
            listOf("download", "unduh", "save file",
                "simpan berkas").any { t.contains(it) } ->
                "download"
            site.isNotBlank() && listOf(
                "open", "visit", "buka", "kunjungi", "browse",
                "akses situs", "go to").any { t.contains(it) } ->
                "open-site"
            site.isNotBlank() -> "open-site"
            else -> "unknown"
        }
    }

    /** Host persis dari teks kartu; subdomain mirip tidak
     *  pernah sama dengan host induk. */
    fun exactHost(raw: String): String {
        var h = raw.trim().lowercase()
        h = h.removePrefix("https://").removePrefix("http://")
        h = h.substringBefore('/').substringBefore('?')
            .substringBefore('#').substringBefore(':')
        return h.trim().trimEnd('.')
    }

    fun decide(
        cfg: Config,
        text: String,
        site: String,
    ): Decision {
        if (!cfg.enabled) return Decision.PENDING
        // Kategori sensitif terkunci kecuali user membuka
        // kategori itu manual untuk akun ini. Semua kategori
        // terdeteksi harus terbuka; satu saja terkunci =
        // manual, walau trust cocok.
        val detected = detectedCategories(text)
        if (!cfg.unlockedCategories.containsAll(detected))
            return Decision.LOCKED
        val host = exactHost(site)
        if (host.isBlank() || host == "muse.ai" ||
            host.endsWith(".muse.ai")) return Decision.PENDING
        // Site harus benar-benar muncul di teks kartu.
        if (!text.lowercase().contains(host))
            return Decision.PENDING
        val cat = category(text, host)
        if (detected.isEmpty() &&
            cat != "open-site" && cat != "download")
            return Decision.PENDING
        // Trust exact-host tetap wajib, termasuk kategori
        // sensitif yang sudah dibuka user.
        return if (host in cfg.trustedSites) Decision.CLICK
        else Decision.PENDING
    }

    // ------------------------------------------------ pending/log

    @Synchronized
    fun pending(c: Context, slot: String): List<Pending> {
        val raw = prefs(c).getString("pending_$slot", null)
            ?: return emptyList()
        val now = System.currentTimeMillis()
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val at = o.optLong("at")
                if (now - at > PENDING_TTL_MS) null
                else Pending(
                    o.optString("fp"), o.optString("site"),
                    o.optString("cat"), o.optString("summary"),
                    at, o.optBoolean("locked"))
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun addPending(c: Context, slot: String, p: Pending) {
        val list = pending(c, slot)
            .filter { it.fingerprint != p.fingerprint }
            .plus(p).takeLast(MAX_PENDING)
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("fp", it.fingerprint)
                .put("site", it.site).put("cat", it.category)
                .put("summary", redact(it.summary).take(240))
                .put("at", it.at).put("locked", it.locked))
        }
        prefs(c).edit().putString("pending_$slot", a.toString())
            .apply()
    }

    @Synchronized
    fun removePending(c: Context, slot: String, fp: String) {
        val list = pending(c, slot)
            .filter { it.fingerprint != fp }
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("fp", it.fingerprint)
                .put("site", it.site).put("cat", it.category)
                .put("summary", it.summary).put("at", it.at)
                .put("locked", it.locked))
        }
        prefs(c).edit().putString("pending_$slot", a.toString())
            .apply()
    }

    /** Redaksi secret sebelum log/pending disimpan. */
    fun redact(s: String): String = s
        .replace(Regex("""(?i)(otp|pin|password|kata sandi|kode)\D{0,12}[0-9]{4,8}"""), "$1 [diredaksi]")
        .replace(Regex("""[A-Za-z0-9_\-]{24,}"""), "[diredaksi]")
        .replace(Regex("""[\w.+-]+@[\w-]+\.[\w.]+"""), "[email]")

    @Synchronized
    fun log(c: Context, slot: String, entry: String) {
        val raw = prefs(c).getString("log_$slot", null)
        val list = try {
            val a = if (raw == null) JSONArray() else JSONArray(raw)
            (0 until a.length()).map { a.optString(it) }
        } catch (_: Exception) {
            emptyList()
        }
        val next = (list + redact(entry).take(300))
            .takeLast(MAX_LOG)
        prefs(c).edit()
            .putString("log_$slot", JSONArray(next).toString())
            .apply()
    }

    @Synchronized
    fun logs(c: Context, slot: String): List<String> {
        val raw = prefs(c).getString("log_$slot", null)
            ?: return emptyList()
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).map { a.optString(it) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    // ------------------------------------------------ page scripts

    /**
     * Scan kartu: pasangan Allow/Deny terlihat dalam
     * kontainer yang sama, di luar transkrip chat
     * (role=log). Halaman hanya melapor fingerprint,
     * site, summary terbatas. Trust list tidak masuk sini.
     * DOM kartu muse.ai asli belum terverifikasi; kalau
     * tidak cocok, fitur diam (tidak klik apa pun).
     */
    val SCAN_JS = """
(function(){
 if(window.__msAutoApprove)return; window.__msAutoApprove=1;
 var ALLOW=['allow','approve','accept','izinkan','setujui'];
 var DENY=['deny','reject','decline','tolak','batalkan'];
 function vis(el){var r=el.getBoundingClientRect();
  return r.width>0&&r.height>0&&
   getComputedStyle(el).visibility!=='hidden'&&
   getComputedStyle(el).display!=='none';}
 function label(el){return (el.innerText||el.value||
  el.getAttribute('aria-label')||'').trim().toLowerCase();}
 function hash(s){var h=0;for(var i=0;i<s.length;i++){
  h=((h<<5)-h+s.charCodeAt(i))|0;}return 'fp'+h;}
 function scan(){
  try{
   if(location.hostname!=='muse.ai'&&
      !location.hostname.endsWith('.muse.ai'))return;
   var btns=[].slice.call(document.querySelectorAll(
    'button,[role=button],input[type=button],input[type=submit]'))
    .filter(function(b){return vis(b)&&!b.disabled;})
    .slice(0,600);
   var sent=0;
   btns.forEach(function(b){
    if(sent>=5)return;
    if(ALLOW.indexOf(label(b))<0)return;
    if(b.closest('[role=log]'))return;
    var node=b,card=null;
    for(var d=0;d<10&&node;d++){
     node=node.parentElement; if(!node)break;
     var inner=[].slice.call(node.querySelectorAll(
      'button,[role=button]')).filter(vis);
     if(inner.length>8)break;
     var hasDeny=inner.some(function(x){
      return DENY.indexOf(label(x))>=0;});
     if(hasDeny){card=node;break;}
    }
    if(!card||card.closest('[role=log]'))return;
    var text=(card.innerText||'').replace(/\s+/g,' ').trim();
    if(text.length<10||text.length>4000)return;
    if(!/(allow|approve|permission|izin|setuju|akses)/i
        .test(text))return;
    var m=text.match(/(?:https?:\/\/)?([a-z0-9-]+\.)+[a-z]{2,}/i);
    var site=m?m[0]:'';
    var fp=hash(text+'|'+location.pathname);
    if(window.__msClicked&&window.__msClicked[fp])return;
    sent++;
    MuseAutoApproveBridge.report(JSON.stringify({
     fp:fp,site:site,summary:text.slice(0,1000)}));
   });
  }catch(e){}
 }
 setInterval(scan,2000); scan();
})();
""".trimIndent()

    /** Klik sekali sesudah verifikasi ulang fingerprint,
     *  pasangan tombol, dan probe summary di teks utuh.
     *  Guard native sudah lolos sebelum script ini dikirim;
     *  guard kata terkunci dicek ulang di sini. */
    fun clickJs(fingerprint: String, probe: String,
        unlocked: List<String> = emptyList()): String {
        val fp = JSONObject.quote(fingerprint)
        val pr = JSONObject.quote(probe.take(120))
        val stillLocked = CATEGORY_PATTERNS
            .filterKeys { it !in unlocked }.values.flatten()
        val lockedJs = JSONObject.quote(
            stillLocked.joinToString("|") {
                Regex.escape(it) })
        return """
(function(){
 var ALLOW=['allow','approve','accept','izinkan','setujui'];
 var DENY=['deny','reject','decline','tolak','batalkan'];
 var LOCKED=new RegExp($lockedJs||'a^','i');
 function vis(el){var r=el.getBoundingClientRect();
  return r.width>0&&r.height>0;}
 function label(el){return (el.innerText||el.value||
  el.getAttribute('aria-label')||'').trim().toLowerCase();}
 function hash(s){var h=0;for(var i=0;i<s.length;i++){
  h=((h<<5)-h+s.charCodeAt(i))|0;}return 'fp'+h;}
 window.__msClicked=window.__msClicked||{};
 if(window.__msClicked[$fp])return;
 var btns=[].slice.call(document.querySelectorAll(
  'button,[role=button]')).filter(function(b){
   return vis(b)&&!b.disabled;}).slice(0,600);
 for(var i=0;i<btns.length;i++){
  var b=btns[i];
  if(ALLOW.indexOf(label(b))<0)continue;
  if(b.closest('[role=log]'))continue;
  var node=b,card=null;
  for(var d=0;d<10&&node;d++){
   node=node.parentElement; if(!node)break;
   var inner=[].slice.call(node.querySelectorAll(
    'button,[role=button]')).filter(vis);
   if(inner.length>8)break;
   if(inner.some(function(x){
     return DENY.indexOf(label(x))>=0;})){card=node;break;}
  }
  if(!card)continue;
  var text=(card.innerText||'').replace(/\s+/g,' ').trim();
  if(hash(text+'|'+location.pathname)!==$fp)continue;
  if(text.indexOf($pr)<0)continue;
  if(LOCKED.test(text))return;
  window.__msClicked[$fp]=1;
  b.click();
  MuseAutoApproveBridge.report(JSON.stringify({
   fp:$fp,site:'',summary:'',clicked:true}));
  return;
 }
})();
""".trimIndent()
    }
}
