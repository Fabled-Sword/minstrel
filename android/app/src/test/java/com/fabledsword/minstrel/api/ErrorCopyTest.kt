package com.fabledsword.minstrel.api

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

class ErrorCopyTest {
    private fun httpError(
        status: Int,
        body: String,
    ): HttpException =
        HttpException(
            Response.error<Unit>(status, body.toResponseBody("application/json".toMediaType())),
        )

    @Test
    fun libraryNotWritableAppendsTheServerDetail() {
        val detail =
            "Minstrel runs as uid 1000, gid 1000 and cannot delete from /music/A " +
                "(read-only file system). The library mount must be writable by that user. " +
                "Nothing was deleted."
        val e = httpError(409, """{"error":{"code":"library_not_writable","message":"$detail"}}""")

        assertEquals(
            "${ErrorCopy.messageFor("library_not_writable")} $detail",
            ErrorCopy.fromThrowable(e),
        )
    }

    @Test
    fun detailCodeWithoutAMessageShowsTheCopyAlone() {
        val e = httpError(409, """{"error":{"code":"library_not_writable","message":""}}""")

        assertEquals(ErrorCopy.messageFor("library_not_writable"), ErrorCopy.fromThrowable(e))
    }

    // Server messages are usually internal detail; appending them for every
    // code would leak driver errors into snackbars. This pins the scope.
    @Test
    fun otherCodesNeverCarryTheServerMessage() {
        val e = httpError(404, """{"error":{"code":"track_not_found","message":"pgx: no rows"}}""")

        assertEquals(ErrorCopy.messageFor("track_not_found"), ErrorCopy.fromThrowable(e))
    }

    @Test
    fun anUnparseableBodyFallsBackToUnknown() {
        val e = httpError(500, "not json")

        assertEquals(ErrorCopy.messageFor("unknown"), ErrorCopy.fromThrowable(e))
    }

    @Test
    fun transportFailureMapsToConnectionRefused() {
        assertEquals(
            ErrorCopy.messageFor("connection_refused"),
            ErrorCopy.fromThrowable(IOException("refused")),
        )
    }

    // The copy is the web app's error-copy.json, so codes only the web had
    // before (a server shutting down, a bad setting) now read the same here,
    // and an unknown code still falls back rather than showing nothing.
    @Test
    fun theCopyIsTheWebAppsWording() {
        assertEquals("The server is shutting down. Try again in a moment.", ErrorCopy.messageFor("shutting_down"))
        assertEquals("Password must be at least 8 characters.", ErrorCopy.messageFor("password_too_short"))
        assertEquals("Something went wrong.", ErrorCopy.messageFor("no_such_code"))
    }

    // The detail codes are the web's list too: invalid_setting names the
    // field and its range, which the fixed copy can't.
    @Test
    fun theWebsDetailCodesAppendTheServerMessage() {
        val e = httpError(400, """{"error":{"code":"invalid_setting","message":"volume must be 0-100"}}""")

        assertEquals("${ErrorCopy.messageFor("invalid_setting")} volume must be 0-100", ErrorCopy.fromThrowable(e))
    }
}
