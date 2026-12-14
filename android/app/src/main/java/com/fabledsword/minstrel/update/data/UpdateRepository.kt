package com.fabledsword.minstrel.update.data

import com.fabledsword.minstrel.api.ErrorCopy
import com.fabledsword.minstrel.models.UpdateInfo
import com.fabledsword.minstrel.models.wire.UpdateInfoWire
import com.fabledsword.minstrel.update.api.ClientVersionApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import okhttp3.ResponseBody
import retrofit2.HttpException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection.HTTP_NOT_FOUND
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException

/** What asking the server for its app came to. */
sealed interface Offer {
    /** The server's app is another build than this one, and installs over it. */
    data class Newer(
        val info: UpdateInfo,
    ) : Offer

    /** This is the server's app, or the same app built again, or the server has none to offer. */
    data object Current : Offer

    /** The server could not be asked. [message] says why, for the About card. */
    data class Problem(
        val message: String,
    ) : Offer
}

/** What a download came to. */
sealed interface Download {
    data class Ready(
        val apk: File,
    ) : Download

    data class Problem(
        val message: String,
    ) : Download
}

/** Opens the server's APK for reading. The caller closes the body. */
fun interface ApkSource {
    suspend fun open(apkUrl: String): ResponseBody
}

/**
 * Whether the server offers a newer app than this one, and fetching it.
 *
 * One way a package arrives, whether [UpdateFetchWorker] brought it down
 * ahead on Wi-Fi or the listener pressed Update: [download]. The two take
 * turns, and each looks first for what the other already brought, so
 * nothing is downloaded twice. A package only gets its build's name once
 * it checked out against the size and digest the server gave, so a file at
 * that name is that build, whole ([ready]).
 *
 * A debug build is never offered one ([offers] false): it is signed with the
 * debug key, so the platform would refuse the release build over it anyway.
 */
class UpdateRepository(
    private val api: ClientVersionApi,
    private val apk: ApkSource,
    private val dir: File,
    private val installedCode: Long,
    private val installedName: String,
    private val offers: Boolean,
    // A download left by older builds of the app, which nothing else removes.
    private val legacyApk: File? = null,
) {
    private val turns = Mutex()
    private val fetched = MutableStateFlow(0f)

    /**
     * How far the download under way has got, 0 to 1, whichever caller
     * started it. An Update tap that arrives while the Wi-Fi fetch is
     * already bringing the build down waits its turn behind it, and follows
     * this to show that download moving rather than a bar stuck at zero.
     * Back to 0 once no download is running.
     */
    val downloadProgress: StateFlow<Float> = fetched.asStateFlow()

    suspend fun check(): Offer {
        if (!offers) return Offer.Current
        return try {
            val info = api.getVersion().toDomain()
            if (isUpdateAvailable(info.code, info.version, installedCode, installedName)) {
                Offer.Newer(info)
            } else {
                Offer.Current
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            // 404 is the server saying it bundles no app: nothing to offer.
            if (e.code() == HTTP_NOT_FOUND) Offer.Current else Offer.Problem(ErrorCopy.fromThrowable(e))
        } catch (e: IOException) {
            Offer.Problem(ErrorCopy.fromThrowable(e))
        } catch (e: SerializationException) {
            Offer.Problem(ErrorCopy.fromThrowable(e))
        }
    }

    /** The package for [info], when it is already here and whole. */
    fun ready(info: UpdateInfo): File? = waiting(info).takeIf { it.isFile && it.length() == info.sizeBytes }

    /**
     * The server's app, checked against the size and digest the server gave,
     * so what is handed to the installer is the build that was offered, all
     * of it. [progress] is called with 0 to 1 as it arrives.
     */
    suspend fun download(
        info: UpdateInfo,
        progress: (Float) -> Unit,
    ): Download = turns.withLock { ready(info)?.let { Download.Ready(it) } ?: fetch(info, progress) }

    /** Drops every package kept here: none is on offer any more. */
    suspend fun tidy() {
        turns.withLock {
            withContext(Dispatchers.IO) {
                dir.listFiles()?.forEach { it.delete() }
                legacyApk?.delete()
            }
        }
    }

    /**
     * Writes to a part file and gives it the build's name only once it
     * checks out, so a download cut off partway is never taken for one that
     * finished. Any package for another build goes then.
     */
    private suspend fun fetch(
        info: UpdateInfo,
        progress: (Float) -> Unit,
    ): Download {
        val target = waiting(info)
        val part = File(dir, target.name + PART)
        fetched.value = 0f
        return try {
            val digest =
                withContext(Dispatchers.IO) {
                    save(apk.open(info.apkUrl), part, info.sizeBytes) { done ->
                        fetched.value = done
                        progress(done)
                    }
                }
            withContext(Dispatchers.IO) { settle(info, part, target, digest) }
        } catch (e: CancellationException) {
            part.delete()
            throw e
        } catch (e: IOException) {
            part.delete()
            Download.Problem("Couldn't download the update: ${ErrorCopy.fromThrowable(e)}")
        } finally {
            fetched.value = 0f
        }
    }

    private fun settle(
        info: UpdateInfo,
        part: File,
        target: File,
        digest: String,
    ): Download {
        // A server that predates the digest leaves the size as the only check.
        val whole =
            part.length() == info.sizeBytes &&
                (info.sha256.isEmpty() || digest.equals(info.sha256, ignoreCase = true))
        return if (whole && part.renameTo(target)) {
            dir.listFiles()?.filter { it != target }?.forEach { it.delete() }
            Download.Ready(target)
        } else {
            part.delete()
            Download.Problem("The download did not match the app the server offered. Try again.")
        }
    }

    /** Where the package for [info] waits: named for its build. */
    private fun waiting(info: UpdateInfo): File =
        File(dir, "minstrel-${info.code ?: info.version.replace(UNSAFE, "_")}.apk")

    private companion object {
        const val PART = ".part"
        val UNSAFE = Regex("[^A-Za-z0-9._-]")
    }
}

private fun UpdateInfoWire.toDomain(): UpdateInfo =
    UpdateInfo(
        version = version,
        code = code,
        channel = channel,
        apkUrl = apkUrl,
        sizeBytes = sizeBytes,
        sha256 = sha256,
    )

/** Writes [body] to [file], reporting progress against [size], and returns the SHA-256 written, in hex. */
internal fun save(
    body: ResponseBody,
    file: File,
    size: Long,
    progress: (Float) -> Unit,
): String {
    file.parentFile?.mkdirs()
    val digest = MessageDigest.getInstance("SHA-256")
    // Closing the stream closes the body.
    body.byteStream().use { input ->
        file.outputStream().use { output -> copy(input, output, digest) { written -> report(written, size, progress) } }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private fun copy(
    input: InputStream,
    output: OutputStream,
    digest: MessageDigest,
    written: (Long) -> Unit,
) {
    val buffer = ByteArray(BUFFER_BYTES)
    var total = 0L
    var read = input.read(buffer)
    while (read >= 0) {
        output.write(buffer, 0, read)
        digest.update(buffer, 0, read)
        total += read
        written(total)
        read = input.read(buffer)
    }
}

private fun report(
    written: Long,
    size: Long,
    progress: (Float) -> Unit,
) {
    if (size > 0) progress((written.toFloat() / size).coerceAtMost(1f))
}

private const val BUFFER_BYTES = 64 * 1024

/**
 * True when [serverName] / [serverCode] should be offered over the installed
 * build. Two questions, each asked of the value that answers it.
 *
 * **May it be installed over this one** is the ordering key's, whenever the
 * server sends one: it is the same value Android's package installer
 * compares, so an offer made on it is an install the platform will take.
 *
 * **Is it another app at all** is the name's, compared for equality only.
 * Every server image builds the app again at a later minute, so the code
 * rises with a CI re-run or a change outside the shipped set while the app
 * itself does not; asking only the first question offered the installed app
 * to itself after each one.
 *
 * Name ordering survives only as the fallback for a server that predates the
 * code. A null code means "this server cannot tell me" — never "zero" —
 * because treating absent as zero would rank every such server as infinitely
 * old and offer its build to everyone, forever.
 */
fun isUpdateAvailable(
    serverCode: Long?,
    serverName: String,
    installedCode: Long,
    installedName: String,
): Boolean =
    if (serverCode != null) {
        serverCode > installedCode && serverName != installedName
    } else {
        isVersionNewer(serverName, installedName)
    }

/**
 * True when [server] is strictly newer than [installed]. Splits both
 * strings on `.`, parses
 * each component as an int (non-numeric = 0), pads the shorter list
 * with zeros, then compares component-wise. Handles our date-style
 * versions (2026.05.10.1) which exceed semver's three-part shape,
 * and treats "2026.05.10" as equal to "2026.05.10.0".
 *
 * Falls back to string inequality when neither side parsed any
 * non-zero component (branch-name builds like "main" vs "dev") so
 * a dev build still gets the banner.
 */
fun isVersionNewer(
    server: String,
    installed: String,
): Boolean {
    val svr = parseVersion(server)
    val ins = parseVersion(installed)
    if (svr.all { it == 0 } && ins.all { it == 0 }) {
        return server.removePrefix("v") != installed.removePrefix("v")
    }
    val n = maxOf(svr.size, ins.size)
    val svrPadded = svr + List(n - svr.size) { 0 }
    val insPadded = ins + List(n - ins.size) { 0 }
    return compareComponentWise(svrPadded, insPadded)
}

private fun parseVersion(v: String): List<Int> = v.removePrefix("v").split('.').map { it.toIntOrNull() ?: 0 }

private fun compareComponentWise(
    svr: List<Int>,
    ins: List<Int>,
): Boolean =
    svr
        .zip(ins)
        .firstOrNull { (a, b) -> a != b }
        ?.let { (a, b) -> a > b }
        ?: false
