package com.kevinxu.rimlight.data

import com.kevinxu.rimlight.data.local.StorageException
import com.kevinxu.rimlight.data.remote.ApiException
import com.kevinxu.rimlight.data.remote.TokenExpiredException
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.io.IOException
import kotlinx.serialization.SerializationException

/** What went wrong, in words for the player. The system has its own, but they are in English and full of server addresses. */
fun Throwable.explain(): String = when (this) {
    is ApiException, is TokenExpiredException, is StorageException -> message.orEmpty()
    // These are IOExceptions as well.
    is HttpRequestTimeoutException, is ConnectTimeoutException, is SocketTimeoutException -> "服务器太久没有回应，请稍后再试"
    is IOException -> "连不上服务器，请检查网络或代理"
    // An error page, or the sign-in page of a public Wi-Fi.
    is SerializationException -> "服务器的回答读不出来，请稍后再试"
    else -> "出了点问题，请稍后再试"
}
