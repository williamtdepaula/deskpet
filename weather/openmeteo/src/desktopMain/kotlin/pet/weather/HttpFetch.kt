package pet.weather

import kotlinx.coroutines.future.await
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

private val client by lazy { HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build() }

/** The body of a successful GET; anything else throws. */
suspend fun httpFetch(url: String): String {
    val request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8)).build()
    val response = client.sendAsync(request, HttpResponse.BodyHandlers.ofString()).await()
    check(response.statusCode() == 200) { "HTTP ${response.statusCode()}" }
    return response.body()
}
