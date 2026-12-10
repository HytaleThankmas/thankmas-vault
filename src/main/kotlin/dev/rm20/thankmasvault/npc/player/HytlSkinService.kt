package dev.rm20.thankmasvault.npc.player

import com.google.gson.JsonParser
import com.hypixel.hytale.protocol.PlayerSkin
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

object HytlSkinService {

    private const val BASE_URL = "https://api.hytl.skin/character/"
    private const val MAX_RATE_LIMIT_RETRIES = 2
    private const val INITIAL_BACKOFF_MS = 500L
    private const val MAX_BACKOFF_MS = 5000L

    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(6))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    /**
     * Look up a character's skin cosmetics from api.hytl.skin by username or UUID.
     *
     * @param identifier The player username or UUID
     * @return PlayerSkin, or null if not found/error
     */
    fun fetchSkinByUsername(identifier: String): CompletableFuture<PlayerSkin?> {
        val trimmed = identifier.trim()
        if (trimmed.isEmpty()) return CompletableFuture.completedFuture(null)

        val apiUri = try {
            val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8).replace("+", "%20")
            URI.create("$BASE_URL$encoded")
        } catch (_: Throwable) {
            return CompletableFuture.completedFuture(null)
        }

        val request = HttpRequest.newBuilder()
            .uri(apiUri)
            .header("User-Agent", "ThankmasVault/1.0 (HytaleServerPlugin)")
            .header("Accept", "application/json")
            .timeout(Duration.ofSeconds(8))
            .GET()
            .build()

        return sendWithBackoff(request, attempt = 0)
    }

    private fun sendWithBackoff(request: HttpRequest, attempt: Int): CompletableFuture<PlayerSkin?> {
        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString())
            .thenCompose { response ->
                when (response.statusCode()) {
                    200 -> CompletableFuture.completedFuture(parseSkinFromApiJson(response.body()))
                    429 -> {
                        if (attempt >= MAX_RATE_LIMIT_RETRIES) {
                            CompletableFuture.completedFuture(null)
                        } else {
                            val delayMs = computeBackoffMs(response, attempt)
                            val delayedExecutor = CompletableFuture.delayedExecutor(delayMs, TimeUnit.MILLISECONDS)
                            CompletableFuture.supplyAsync({ }, delayedExecutor)
                                .thenCompose { sendWithBackoff(request, attempt + 1) }
                        }
                    }
                    else -> CompletableFuture.completedFuture(null)
                }
            }
            .exceptionally {
                null
            }
    }

    private fun computeBackoffMs(response: HttpResponse<String>, attempt: Int): Long {
        val retryAfterSeconds = response.headers().firstValue("Retry-After").orElse(null)?.toLongOrNull()
        if (retryAfterSeconds != null && retryAfterSeconds > 0) {
            return (retryAfterSeconds * 1000L).coerceAtMost(MAX_BACKOFF_MS)
        }
        return (INITIAL_BACKOFF_MS shl attempt).coerceAtMost(MAX_BACKOFF_MS)
    }

    private fun parseSkinFromApiJson(json: String): PlayerSkin? {
        return try {
            val root = JsonParser.parseString(json)
            if (!root.isJsonObject) return null
            val s = root.asJsonObject
            val skin = PlayerSkin()

            fun getStr(key: String): String? {
                val el = s.get(key) ?: return null
                return if (el.isJsonPrimitive) el.asString else null
            }

            skin.bodyCharacteristic = getStr("bodyCharacteristic")
            skin.underwear = getStr("underwear")
            skin.face = getStr("face")
            skin.ears = getStr("ears")
            skin.mouth = getStr("mouth")
            skin.haircut = getStr("haircut")
            skin.facialHair = getStr("facialHair")
            skin.eyebrows = getStr("eyebrows")
            skin.eyes = getStr("eyes")
            skin.pants = getStr("pants")
            skin.overpants = getStr("overpants")
            skin.undertop = getStr("undertop")
            skin.overtop = getStr("overtop")
            skin.shoes = getStr("shoes")
            skin.headAccessory = getStr("headAccessory")
            skin.faceAccessory = getStr("faceAccessory")
            skin.earAccessory = getStr("earAccessory")
            skin.skinFeature = getStr("skinFeature")
            skin.gloves = getStr("gloves")
            skin.cape = getStr("cape")

            AppearanceHelper.ensureValidSkin(skin)
        } catch (_: Throwable) {
            null
        }
    }
}
