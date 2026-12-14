package com.fabledsword.minstrel.testutil

import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.HttpException
import retrofit2.Response

/** The HttpException Retrofit throws when the server answers [status] with an empty body. */
fun httpError(status: Int) = HttpException(Response.error<Unit>(status, "".toResponseBody()))
