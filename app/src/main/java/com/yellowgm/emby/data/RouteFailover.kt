package com.yellowgm.emby.data

import kotlinx.coroutines.CancellationException

internal sealed interface RouteAttemptResult<out T> {
    data class Connected<T>(val value: T) : RouteAttemptResult<T>
    data class Exhausted(val lastFailure: Exception?) : RouteAttemptResult<Nothing>
}

// long：线路回退要保留配置顺序并隔离单条线路失败，只有调用方取消时才中止整轮尝试。
internal suspend fun <Candidate, Value> firstSuccessfulRoute(
    candidates: Iterable<Candidate>,
    attempt: suspend (Candidate) -> Value,
): RouteAttemptResult<Value> {
    var lastFailure: Exception? = null
    for (candidate in candidates) {
        try {
            return RouteAttemptResult.Connected(attempt(candidate))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            lastFailure = failure
        }
    }
    return RouteAttemptResult.Exhausted(lastFailure)
}
