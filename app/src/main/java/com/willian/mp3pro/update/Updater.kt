package com.willian.mp3pro.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.willian.mp3pro.BuildConfig
import com.willian.mp3pro.data.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.concurrent.atomic.AtomicBoolean

/** Com que frequência o app procura sozinho por uma versão nova. */
enum class UpdateFreq(val id: String, val label: String) {
    MANUAL("manual", "Só quando eu pedir"),
    OPEN("open", "Sempre que eu abrir o app"),
    DAILY("daily", "Uma vez por dia"),
    WEEKLY("weekly", "Uma vez por semana");

    companion object {
        fun from(id: String?): UpdateFreq = entries.firstOrNull { it.id == id } ?: OPEN
    }
}

/** Dados da Release mais recente publicada no GitHub. */
data class ReleaseInfo(
    val tag: String,
    val versionName: String,
    val versionCode: Long,
    val publishedAt: String,
    val notes: String,
    val apkUrl: String,
    val size: Long
) {
    fun publishedLabel(): String = try {
        OffsetDateTime.parse(publishedAt)
            .atZoneSameInstant(ZoneId.of("America/Sao_Paulo"))
            .format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
    } catch (e: Exception) {
        ""
    }

    fun toJson(): String = JSONObject()
        .put("tag", tag)
        .put("name", versionName)
        .put("code", versionCode)
        .put("published", publishedAt)
        .put("notes", notes)
        .put("url", apkUrl)
        .put("size", size)
        .toString()

    companion object {
        fun fromJson(text: String?): ReleaseInfo? {
            if (text.isNullOrBlank()) return null
            return try {
                val j = JSONObject(text)
                ReleaseInfo(
                    tag = j.getString("tag"),
                    versionName = j.getString("name"),
                    versionCode = j.getLong("code"),
                    publishedAt = j.optString("published"),
                    notes = j.optString("notes"),
                    apkUrl = j.getString("url"),
                    size = j.optLong("size")
                )
            } catch (e: Exception) {
                null
            }
        }
    }
}

/** Tudo o que a tela "Update" precisa para se desenhar. */
data class UpdateUi(
    val installedName: String = BuildConfig.VERSION_NAME,
    val installedCode: Long = BuildConfig.VERSION_CODE.toLong(),
    val release: ReleaseInfo? = null,
    val checking: Boolean = false,
    val checkError: String? = null,
    val lastCheck: Long = 0L,
    val ignoredCode: Long = 0L,
    val downloading: Boolean = false,
    val done: Long = 0L,
    val total: Long = 0L,
    val message: String? = null,
    val downloadError: String? = null,
    val readyToInstall: Boolean = false,
    val freq: UpdateFreq = UpdateFreq.OPEN,
    val hour: Int = 9,
    val minute: Int = 0
) {
    /** Existe uma Release mais nova que a instalada. */
    val newer: Boolean get() = (release?.versionCode ?: 0L) > installedCode

    /** Há versão nova e eu não mandei ignorar: é isso que acende o selo. */
    val hasNew: Boolean get() = newer && ignoredCode != (release?.versionCode ?: -1L)
}

private class UpdateException(message: String) : Exception(message)

/**
 * Procura a versão nova nas Releases do GitHub e instala por cima do app.
 * Nada é baixado nem instalado sem o usuário tocar em "Atualizar agora".
 */
object Updater {
    private const val FILE = "updater"
    private const val K_LAST = "last_check"
    private const val K_LAST_AUTO = "last_auto"
    private const val K_REL = "release"
    private const val K_IGNORED = "ignored_code"
    private const val K_FREQ = "freq"
    private const val K_HOUR = "hour"
    private const val K_MINUTE = "minute"

    /** Nome fixo do APK anexado em cada Release (o workflow publica com este nome). */
    const val APK_NAME = "Mp3ProPlayer.apk"
    private const val UA = "MP3ProPlayer-Updater"
    private const val MIN_APK_BYTES = 1_000_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val checkingNow = AtomicBoolean(false)
    private val downloadingNow = AtomicBoolean(false)

    private val _ui = MutableStateFlow(UpdateUi())
    val ui: StateFlow<UpdateUi> = _ui.asStateFlow()

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Carrega o que ficou guardado (última busca, versão ignorada, frequência). */
    fun init(ctx: Context) {
        val p = prefs(ctx)
        _ui.value = UpdateUi(
            release = ReleaseInfo.fromJson(p.getString(K_REL, null)),
            lastCheck = p.getLong(K_LAST, 0L),
            ignoredCode = p.getLong(K_IGNORED, 0L),
            freq = UpdateFreq.from(p.getString(K_FREQ, null)),
            hour = p.getInt(K_HOUR, 9),
            minute = p.getInt(K_MINUTE, 0)
        )
    }

    // ---- Ajustes --------------------------------------------------------------------

    fun setFreq(ctx: Context, freq: UpdateFreq) {
        prefs(ctx).edit().putString(K_FREQ, freq.id).apply()
        _ui.update { it.copy(freq = freq) }
    }

    fun setTime(ctx: Context, hour: Int, minute: Int) {
        prefs(ctx).edit().putInt(K_HOUR, hour).putInt(K_MINUTE, minute).apply()
        _ui.update { it.copy(hour = hour, minute = minute) }
    }

    /** Ignora a versão encontrada (tira o selo) ou volta a avisar. */
    fun setIgnored(ctx: Context, ignore: Boolean) {
        val code = if (ignore) (_ui.value.release?.versionCode ?: 0L) else 0L
        prefs(ctx).edit().putLong(K_IGNORED, code).apply()
        _ui.update { it.copy(ignoredCode = code) }
    }

    // ---- Busca ----------------------------------------------------------------------

    /** Busca automática: chamada quando o app abre ou volta ao primeiro plano. */
    fun autoCheckIfDue(ctx: Context) {
        val s = _ui.value
        if (s.freq == UpdateFreq.MANUAL || s.checking || s.downloading || s.readyToInstall) return
        val now = System.currentTimeMillis()
        val last = prefs(ctx).getLong(K_LAST_AUTO, 0L)
        val todayAt = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, s.hour)
            set(Calendar.MINUTE, s.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val day = 24L * 60 * 60 * 1000
        val due = when (s.freq) {
            UpdateFreq.OPEN -> now - last >= 5L * 60 * 1000
            UpdateFreq.DAILY -> now >= todayAt && last < todayAt
            UpdateFreq.WEEKLY -> now >= todayAt && (last == 0L || now - last >= 7 * day - 30L * 60 * 1000)
            UpdateFreq.MANUAL -> false
        }
        if (!due) return
        prefs(ctx).edit().putLong(K_LAST_AUTO, now).apply()
        check(ctx)
    }

    /** Consulta a Release mais recente. Não baixa nada. */
    fun check(ctx: Context) {
        val app = ctx.applicationContext
        if (!checkingNow.compareAndSet(false, true)) return
        _ui.update { it.copy(checking = true, checkError = null) }
        scope.launch {
            try {
                val rel = fetchLatest()
                val now = System.currentTimeMillis()
                prefs(app).edit().putLong(K_LAST, now).putString(K_REL, rel.toJson()).apply()
                _ui.update { it.copy(release = rel, lastCheck = now, checking = false) }
            } catch (e: UpdateException) {
                _ui.update { it.copy(checking = false, checkError = e.message) }
            } catch (e: IOException) {
                _ui.update { it.copy(checking = false, checkError = "Sem conexão com a internet. Tente de novo mais tarde.") }
            } catch (e: Exception) {
                _ui.update { it.copy(checking = false, checkError = "Não foi possível verificar: ${e.message ?: e.javaClass.simpleName}") }
            } finally {
                checkingNow.set(false)
            }
        }
    }

    private fun fetchLatest(): ReleaseInfo {
        val repo = BuildConfig.UPDATE_REPO
        if (repo.isBlank()) {
            throw UpdateException("Este APK não sabe de qual repositório buscar atualizações (foi compilado fora do GitHub).")
        }
        val req = Request.Builder()
            .url("https://api.github.com/repos/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", UA)
            .build()
        return Http.client.newCall(req).execute().use { resp ->
            if (resp.code == 404) {
                throw UpdateException("Nenhuma Release encontrada. Confira se o repositório é público e se já existe uma Release publicada.")
            }
            if (resp.code == 403 || resp.code == 429) {
                throw UpdateException("O GitHub limitou as consultas por enquanto. Tente de novo em alguns minutos.")
            }
            if (!resp.isSuccessful) {
                throw UpdateException("O GitHub respondeu com erro HTTP ${resp.code}.")
            }
            parseRelease(resp.body?.string().orEmpty())
        }
    }

    private fun parseRelease(text: String): ReleaseInfo {
        val j = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw UpdateException("Resposta do GitHub em formato inesperado.")
        }
        val tag = j.optString("tag_name")
        val m = Regex("^v?(.+)-(\\d+)$").find(tag)
            ?: throw UpdateException("A Release \"$tag\" não está no formato vVERSÃO-CÓDIGO.")
        val name = m.groupValues[1]
        val code = m.groupValues[2].toLongOrNull()
            ?: throw UpdateException("Código de versão inválido na tag \"$tag\".")

        val assets = j.optJSONArray("assets")
        var apkUrl = ""
        var apkSize = 0L
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val n = a.optString("name")
                if (!n.endsWith(".apk", ignoreCase = true)) continue
                if (apkUrl.isEmpty() || n == APK_NAME) {
                    apkUrl = a.optString("browser_download_url")
                    apkSize = a.optLong("size")
                }
                if (n == APK_NAME) break
            }
        }
        if (apkUrl.isEmpty()) throw UpdateException("A Release \"$tag\" não tem arquivo .apk anexado.")

        val notes = j.optString("body")
            .lines()
            .filterNot { it.trim().startsWith("versionCode:", ignoreCase = true) }
            .joinToString("\n")
            .trim()

        return ReleaseInfo(
            tag = tag,
            versionName = name,
            versionCode = code,
            publishedAt = j.optString("published_at"),
            notes = notes,
            apkUrl = apkUrl,
            size = apkSize
        )
    }

    // ---- Download e instalação -----------------------------------------------------

    private fun updateDir(ctx: Context) = File(ctx.cacheDir, "update")

    private fun clearDir(ctx: Context) {
        updateDir(ctx).listFiles()?.forEach { it.delete() }
    }

    /**
     * Apaga o APK que sobrou da última atualização. Chamada toda vez que o app abre:
     * durante a instalação o Android ainda lê o arquivo, então a limpeza só pode
     * acontecer na abertura seguinte.
     */
    fun cleanup(ctx: Context) {
        if (downloadingNow.get() || _ui.value.readyToInstall) return
        try {
            clearDir(ctx.applicationContext)
        } catch (e: Exception) {
            // Se não deu para apagar agora, tenta de novo na próxima abertura.
        }
    }

    /** "Atualizar agora": baixa dentro do app e abre o instalador do Android. */
    fun startUpdate(ctx: Context) {
        val app = ctx.applicationContext
        val rel = _ui.value.release ?: return

        if (!app.packageManager.canRequestPackageInstalls()) {
            _ui.update {
                it.copy(
                    message = "Para instalar a atualização, o Android precisa da sua permissão. " +
                        "Ative \"Permitir desta fonte\" na tela que abriu, volte para cá e toque em Atualizar agora de novo."
                )
            }
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${app.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                app.startActivity(intent)
            } catch (e: Exception) {
                // A mensagem acima já explica o caminho manual.
            }
            return
        }

        if (!downloadingNow.compareAndSet(false, true)) return
        try {
            clearDir(app)
        } catch (e: Exception) {
        }
        _ui.update {
            it.copy(
                downloading = true, done = 0L, total = rel.size, message = null,
                downloadError = null, readyToInstall = false
            )
        }
        scope.launch {
            try {
                val file = download(app, rel)
                verify(app, file)
                _ui.update { it.copy(downloading = false, readyToInstall = true) }
                launchInstaller(app)
            } catch (e: Exception) {
                try {
                    clearDir(app)
                } catch (_: Exception) {
                }
                _ui.update {
                    it.copy(
                        downloading = false, readyToInstall = false,
                        downloadError = e.message ?: "Falha desconhecida no download."
                    )
                }
            } finally {
                downloadingNow.set(false)
            }
        }
    }

    /** Botão "Instalar": reabre o instalador com o APK já baixado e conferido. */
    fun installDownloaded(ctx: Context) {
        launchInstaller(ctx.applicationContext)
    }

    private fun download(app: Context, rel: ReleaseInfo): File {
        if (!rel.apkUrl.startsWith("https://")) throw IOException("Endereço de download sem https; recusado por segurança.")
        val dir = updateDir(app).apply { mkdirs() }
        val out = File(dir, APK_NAME)
        val req = Request.Builder().url(rel.apkUrl).header("User-Agent", UA).build()
        Http.client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("O servidor respondeu HTTP ${resp.code} ao baixar o APK.")
            if (!resp.request.url.isHttps) throw IOException("O download foi redirecionado para um endereço sem https; recusado.")
            val body = resp.body ?: throw IOException("O servidor não enviou o arquivo.")
            val declared = body.contentLength()
            val total = if (declared > 0) declared else rel.size
            var done = 0L
            var lastEmit = 0L
            body.byteStream().use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        val t = System.nanoTime()
                        if (t - lastEmit > 250_000_000L) {
                            lastEmit = t
                            val d = done
                            _ui.update { it.copy(done = d, total = total) }
                        }
                    }
                }
            }
            val d = done
            _ui.update { it.copy(done = d, total = total) }
            if (total > 0 && done != total) throw IOException("Download incompleto ($done de $total bytes).")
        }
        return out
    }

    private fun certHashes(info: android.content.pm.PackageInfo?): Set<String> {
        val signers = info?.signingInfo?.apkContentsSigners ?: return emptySet()
        return signers.map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    /** Confere tamanho, pacote, versão e assinatura antes de chamar o instalador. */
    private fun verify(app: Context, file: File) {
        if (!file.exists() || file.length() < MIN_APK_BYTES) {
            throw IOException("O arquivo baixado é pequeno demais para ser o APK.")
        }
        val pm = app.packageManager
        val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
        val archive = pm.getPackageArchiveInfo(file.absolutePath, flags)
            ?: throw IOException("O arquivo baixado não é um APK válido.")
        if (archive.packageName != app.packageName) {
            throw IOException("O APK baixado é de outro aplicativo (${archive.packageName}).")
        }
        if (archive.longVersionCode <= BuildConfig.VERSION_CODE.toLong()) {
            throw IOException("O APK baixado não é mais novo que a versão instalada.")
        }
        val installed = pm.getPackageInfo(app.packageName, flags)
        val a = certHashes(archive)
        val b = certHashes(installed)
        if (a.isNotEmpty() && b.isNotEmpty() && a != b) {
            throw IOException(
                "A assinatura do APK baixado é diferente da do app instalado; o Android recusaria instalar por cima."
            )
        }
    }

    private fun launchInstaller(app: Context) {
        val file = File(updateDir(app), APK_NAME)
        if (!file.exists()) {
            _ui.update { it.copy(readyToInstall = false, downloadError = "O arquivo baixado não está mais disponível. Baixe de novo.") }
            return
        }
        try {
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.updates", file)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(intent)
        } catch (e: Exception) {
            _ui.update {
                it.copy(message = "O Android não abriu o instalador sozinho. Toque em Instalar.")
            }
        }
    }

    /** Intent para baixar pelo navegador (plano B quando o download interno falha). */
    fun browserIntent(): Intent? {
        val url = _ui.value.release?.apkUrl ?: return null
        return Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
