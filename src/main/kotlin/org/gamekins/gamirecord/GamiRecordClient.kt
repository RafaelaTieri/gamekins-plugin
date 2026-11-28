package org.gamekins.gamirecord

import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.core.JsonProcessingException
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

/** Status and retry header only: response bodies may contain participant data. */
class GamiRecordHttpException(val statusCode: Int, val retryAfter: String? = null)
    : IOException("GamiRecord returned HTTP $statusCode")

class GamiRecordClient(
    private val baseUrl: String,
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .build()
) {
    /** Browser-safe ranking: the actor mailbox is deliberately not retained. */
    data class RankingEntry(val position: Int, val name: String, val points: Double)
    data class ProjectRanking(val projectId: String, val projectName: String, val entries: List<RankingEntry>)
    data class EarnedBadge(val badgeIri: String, val name: String?, val description: String?,
        val earnedAt: String?, val statementId: String, val projectIri: String?, val applicationIri: String?)

    private val jsonMapper by lazy {
        jacksonObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
    }

    /** Global external total for the actor, not a project-scoped Gamekins score. */
    fun getAccumulatedPoints(mbox: String): Double {
        require(mbox.startsWith("mailto:") && mbox.length > "mailto:".length)
        val request = HttpRequest.newBuilder()
            .uri(URI.create("${baseUrl.trimEnd('/')}/statements/points/accumulated?mbox=" +
                    URLEncoder.encode(mbox, StandardCharsets.UTF_8)))
            .timeout(Duration.ofSeconds(2))
            .header("Accept", "application/json")
            .GET().build()
        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        if (response.statusCode() !in 200..299) {
            throw GamiRecordHttpException(response.statusCode())
        }
        try {
            val body = jsonMapper.readTree(response.body())
            val points = body?.takeIf { it.isObject }?.get("points")
            if (points == null || !points.isNumber || !points.asDouble().isFinite()) {
                throw IOException("Invalid GamiRecord points response")
            }
            return points.asDouble()
        } catch (e: JsonProcessingException) {
            // Do not retain source snippets containing participant data in exception diagnostics.
            throw IOException("Invalid GamiRecord points response")
        }
    }

    /** Top ten, calculated remotely for the configured project, never from global actor totals. */
    fun getProjectRanking(projectId: String): ProjectRanking {
        require(projectId.isNotBlank() && GamiRecordJobPropertyDescriptor.validateProjectId(projectId) == null)
        val request = HttpRequest.newBuilder()
            .uri(URI.create("${baseUrl.trimEnd('/')}/projects/$projectId/leaderboard?limit=10"))
            .timeout(Duration.ofSeconds(2)).header("Accept", "application/json").GET().build()
        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        if (response.statusCode() !in 200..299) throw GamiRecordHttpException(response.statusCode())
        fun invalid(): Nothing = throw IOException("Invalid GamiRecord ranking response")
        try {
            val body = jsonMapper.readTree(response.body()) ?: invalid()
            val id = body.get("projectId")?.takeIf { it.isTextual }?.asText() ?: invalid()
            val name = body.get("projectName")?.takeIf { it.isTextual }?.asText() ?: invalid()
            if (!id.equals(projectId, ignoreCase = true)) invalid()
            val rows = body.get("leaderboard")?.takeIf { it.isArray && it.size() <= 10 } ?: invalid()
            val actors = mutableSetOf<String>()
            val entries = rows.mapIndexed { index, row ->
                val position = row.get("position")?.takeIf { it.isIntegralNumber && it.canConvertToInt() }
                    ?.asInt() ?: invalid()
                val actor = row.get("mbox")?.takeIf { it.isTextual }?.asText() ?: invalid()
                val participant = row.get("name")?.takeIf { it.isTextual }?.asText() ?: invalid()
                val points = row.get("points")?.takeIf { it.isNumber }?.asDouble() ?: invalid()
                if (position != index + 1 || !actor.startsWith("mailto:") || actor.length <= 7 ||
                    !actors.add(actor) || !points.isFinite() || points < 0) invalid()
                // The API falls back to mbox when no name is available. Do not display that email.
                val displayName = participant.takeUnless {
                    it.isBlank() || it == actor || it == actor.removePrefix("mailto:")
                } ?: "Participant"
                RankingEntry(position, displayName, points)
            }
            return ProjectRanking(id, name, entries)
        } catch (e: JsonProcessingException) {
            throw IOException("Invalid GamiRecord ranking response")
        }
    }

    /** Actor-wide historical grants; callers must apply the selected job's project/application scope. */
    fun getEarnedBadges(mbox: String): List<EarnedBadge> {
        require(mbox.matches(Regex("mailto:[^\\s@]+@[^\\s@]+")))
        val request = HttpRequest.newBuilder()
            .uri(URI.create("${baseUrl.trimEnd('/')}/badges/earned?mbox=" +
                    URLEncoder.encode(mbox, StandardCharsets.UTF_8)))
            .timeout(Duration.ofSeconds(2)).header("Accept", "application/json").GET().build()
        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        if (response.statusCode() !in 200..299) throw GamiRecordHttpException(response.statusCode())
        fun invalid(): Nothing = throw IOException("Invalid GamiRecord badges response")
        try {
            val body = jsonMapper.readTree(response.body()) ?: invalid()
            if (body.get("mbox")?.takeIf { it.isTextual }?.asText() != mbox) invalid()
            val badges = body.get("badges")?.takeIf { it.isArray } ?: invalid()
            val total = body.get("total")?.takeIf { it.isIntegralNumber && it.canConvertToInt() }?.asInt() ?: invalid()
            if (total != badges.size()) invalid()
            return badges.map { badge ->
                fun text(field: String, required: Boolean = false): String? {
                    val value = badge.get(field)
                    if (value == null || value.isNull) return if (required) invalid() else null
                    if (!value.isTextual || (required && value.asText().isBlank())) invalid()
                    return value.asText()
                }
                val iri = text("badgeIri", true)!!
                if (!runCatching { URI(iri).isAbsolute }.getOrDefault(false)) invalid()
                val earnedAt = text("earnedAt")
                if (earnedAt != null && runCatching { java.time.Instant.parse(earnedAt) }.isFailure) invalid()
                // The current endpoint has no imageUrl. Unknown fields are not rendered as URLs.
                EarnedBadge(iri, text("name"), text("description"), earnedAt, text("statementId", true)!!,
                    text("projectIri"), text("applicationIri"))
            }
        } catch (e: JsonProcessingException) {
            throw IOException("Invalid GamiRecord badges response")
        }
    }

    fun sendStatement(statement: String): String {
        val request = HttpRequest.newBuilder()
            .uri(URI.create("${baseUrl.trimEnd('/')}/statements"))
            .timeout(Duration.ofSeconds(10))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    statement,
                    StandardCharsets.UTF_8
                )
            )
            .build()

        val response = httpClient.send(
            request,
            HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
        )

        if (response.statusCode() !in 200..299) {
            throw GamiRecordHttpException(response.statusCode(), response.headers().firstValue("Retry-After").orElse(null))
        }

        return response.body()
    }
}
