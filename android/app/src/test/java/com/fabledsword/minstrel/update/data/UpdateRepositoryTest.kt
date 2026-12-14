package com.fabledsword.minstrel.update.data

import com.fabledsword.minstrel.models.wire.UpdateInfoWire
import com.fabledsword.minstrel.update.api.ClientVersionApi
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import retrofit2.HttpException
import retrofit2.Response
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The fetch worker and the listener's Update both download through here; a
 * package only counts as ready once it is the whole build that was offered.
 */
class UpdateRepositoryTest {
    @TempDir
    lateinit var dir: File

    private val apkBytes = "the newer app".toByteArray()
    private val sha = MessageDigest.getInstance("SHA-256").digest(apkBytes).joinToString("") { "%02x".format(it) }

    private fun wire(
        code: Long? = 200L,
        version: String = "2026.10.26.1200",
        sha256: String = sha,
    ) = UpdateInfoWire(
        version = version,
        code = code,
        sizeBytes = apkBytes.size.toLong(),
        sha256 = sha256,
    )

    private var downloads = 0

    private fun repo(
        version: () -> UpdateInfoWire = { wire() },
        body: () -> ByteArray = { apkBytes },
        offers: Boolean = true,
    ) = UpdateRepository(
        api =
            object : ClientVersionApi {
                override suspend fun getVersion(): UpdateInfoWire = version()
            },
        apk =
            ApkSource {
                downloads += 1
                body().toResponseBody()
            },
        dir = dir,
        installedCode = 100L,
        installedName = "2026.10.20.0900",
        offers = offers,
    )

    @Test
    fun `a newer build is offered`() =
        runTest {
            assertIs<Offer.Newer>(repo().check())
        }

    @Test
    fun `a server with no app to offer is not a problem`() =
        runTest {
            val none = repo(version = { throw HttpException(Response.error<Any>(404, "".toResponseBody())) })
            assertEquals(Offer.Current, none.check())
        }

    @Test
    fun `a server out of reach is a problem, not an all-clear`() =
        runTest {
            assertIs<Offer.Problem>(repo(version = { throw IOException("unreachable") }).check())
        }

    @Test
    fun `a debug build is never offered one`() =
        runTest {
            assertEquals(Offer.Current, repo(offers = false).check())
        }

    @Test
    fun `a build already fetched is installed from disk without a second download`() =
        runTest {
            val r = repo()
            val info = (r.check() as Offer.Newer).info
            assertIs<Download.Ready>(r.download(info) {})
            assertNotNull(r.ready(info))
            val again = r.download(info) {}
            assertIs<Download.Ready>(again)
            assertEquals(1, downloads)
        }

    @Test
    fun `the download under way is visible to anyone waiting on it, and settles back to zero`() =
        runTest {
            val r = repo()
            val info = (r.check() as Offer.Newer).info
            val seen = mutableListOf<Float>()
            r.download(info) { done -> seen += r.downloadProgress.value.also { assertEquals(done, it) } }
            assertEquals(1f, seen.last())
            assertEquals(0f, r.downloadProgress.value)
        }

    @Test
    fun `a download cut off partway is not taken for the build`() =
        runTest {
            val r = repo(body = { apkBytes.copyOf(5) })
            val info = (r.check() as Offer.Newer).info
            assertIs<Download.Problem>(r.download(info) {})
            assertNull(r.ready(info))
            assertTrue(dir.listFiles().orEmpty().isEmpty(), "the part file is removed")
        }

    @Test
    fun `a download that does not match the digest is not taken for the build`() =
        runTest {
            val r = repo(body = { "the other app".toByteArray() }) // same length, other bytes
            val info = (r.check() as Offer.Newer).info
            assertIs<Download.Problem>(r.download(info) {})
            assertNull(r.ready(info))
        }

    @Test
    fun `tidy drops a package kept for a build no longer offered`() =
        runTest {
            val r = repo()
            val info = (r.check() as Offer.Newer).info
            r.download(info) {}
            r.tidy()
            assertNull(r.ready(info))
        }
}
