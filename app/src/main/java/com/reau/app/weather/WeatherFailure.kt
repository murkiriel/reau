package com.reau.app.weather

/** How a failed weather request is told in the ride log: by its HTTP status when the service answered one, else by the kind of the exception; never a message or the address (it has the place). */
internal object WeatherFailure {
    /** The service answered with a status that is not a success ([code]: 429, 503...). Its message is only the code. */
    class Http(val code: Int) : java.io.IOException("HTTP $code")

    /** The ride log's line for [error]: `the request failed: HTTP 429`, or `the request failed: SocketTimeoutException`. */
    fun line(error: Throwable): String = "the request failed: " + if (error is Http) "HTTP ${error.code}" else error.javaClass.simpleName
}
