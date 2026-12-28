package id.monev.widget.data.remote

import id.monev.widget.domain.repository.MonevException
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal data class RawHttpResponse(
    val code: Int,
    val isSuccessful: Boolean,
    val body: String,
    val requestId: String? = null,
    val setCookies: List<String> = emptyList(),
)

internal suspend fun OkHttpClient.executeSuspended(
    request: Request,
    networkErrorMessage: String,
): RawHttpResponse {
    return suspendCancellableCoroutine { continuation ->
        val call = newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            MonevException.NetworkUnavailableException(
                                message = networkErrorMessage,
                                cause = e,
                            ),
                        )
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { res ->
                        val result = runCatching {
                            RawHttpResponse(
                                code = res.code,
                                isSuccessful = res.isSuccessful,
                                body = res.body?.string().orEmpty(),
                                requestId = res.header("x-request-id"),
                                setCookies = res.headers("Set-Cookie"),
                            )
                        }
                        if (continuation.isActive) {
                            result.fold(
                                onSuccess = { continuation.resume(it) },
                                onFailure = { err ->
                                    continuation.resumeWithException(
                                        MonevException.NetworkUnavailableException(
                                            message = networkErrorMessage,
                                            cause = err,
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }
            },
        )
    }
}
