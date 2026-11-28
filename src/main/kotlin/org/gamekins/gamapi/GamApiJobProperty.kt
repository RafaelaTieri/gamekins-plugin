package org.gamekins.gamapi

import hudson.model.Job
import hudson.model.JobProperty
import org.kohsuke.stapler.DataBoundConstructor
import org.kohsuke.stapler.DataBoundSetter

/**
 * Per-job integration settings, persisted by Jenkins in the job's config.xml.
 * Absence of this property, as in existing jobs, means the integration is disabled.
 * This property does not change challenge processing or send statements.
 */
class GamApiJobProperty @DataBoundConstructor constructor(
    val enabled: Boolean,
    baseUrl: String? = null,
    applicationIri: String? = null,
    projectIri: String? = null,
    methodCoverageChallengeIri: String? = null
) : JobProperty<Job<*, *>>() {

    constructor() : this(false)

    val baseUrl: String = baseUrl?.trim().orEmpty()
    val applicationIri: String = applicationIri?.trim().orEmpty()
    val projectIri: String = projectIri?.trim().orEmpty()
    val methodCoverageChallengeIri: String = methodCoverageChallengeIri?.trim().orEmpty()

    // Missing in existing job XML. An absent IRI blocks only this type's new completions.
    @set:DataBoundSetter
    var classCoverageChallengeIri: String? = null
        set(value) { field = normalizeChallengeIri(value, GamApiChallengeType.CLASS_COVERAGE) }

    @set:DataBoundSetter
    var lineCoverageChallengeIri: String? = null
        set(value) { field = normalizeChallengeIri(value, GamApiChallengeType.LINE_COVERAGE) }

    @set:DataBoundSetter
    var branchCoverageChallengeIri: String? = null
        set(value) { field = normalizeChallengeIri(value, GamApiChallengeType.BRANCH_COVERAGE) }

    @set:DataBoundSetter
    var testChallengeIri: String? = null
        set(value) { field = normalizeChallengeIri(value, GamApiChallengeType.TEST) }

    @set:DataBoundSetter
    var buildChallengeIri: String? = null
        set(value) { field = normalizeChallengeIri(value, GamApiChallengeType.BUILD) }

    @set:DataBoundSetter
    var mutationChallengeIri: String? = null
        set(value) { field = normalizeChallengeIri(value, GamApiChallengeType.MUTATION) }

    fun challengeIri(type: GamApiChallengeType): String = when (type) {
        GamApiChallengeType.METHOD_COVERAGE -> methodCoverageChallengeIri
        GamApiChallengeType.MUTATION -> mutationChallengeIri.orEmpty()
        GamApiChallengeType.BUILD -> buildChallengeIri.orEmpty()
        GamApiChallengeType.TEST -> testChallengeIri.orEmpty()
        GamApiChallengeType.BRANCH_COVERAGE -> branchCoverageChallengeIri.orEmpty()
        GamApiChallengeType.CLASS_COVERAGE -> classCoverageChallengeIri.orEmpty()
        GamApiChallengeType.LINE_COVERAGE -> lineCoverageChallengeIri.orEmpty()
    }

    internal fun validChallengeIri(type: GamApiChallengeType, iri: String): Boolean =
        iri.isNotBlank() && GamApiJobPropertyDescriptor.validateIri(iri, true) == null &&
            (type == GamApiChallengeType.METHOD_COVERAGE ||
                iri !in listOf(applicationIri, projectIri, "https://gamapi.dev/activity-types/challenge") &&
                GamApiChallengeType.values().none { it != type && challengeIri(it) == iri })

    private fun normalizeChallengeIri(value: String?, type: GamApiChallengeType): String? {
        val iri = value?.trim().orEmpty()
        require(iri.isEmpty() || GamApiJobPropertyDescriptor.validateIri(iri, true) == null) {
            "Challenge IRI must be absolute and must not contain credentials"
        }
        require(iri.isEmpty() || validChallengeIri(type, iri)) {
            "Each challenge type must have its own Challenge IRI"
        }
        return iri.takeIf { it.isNotEmpty() }
    }

    // Optional for old job XML and for integrations that only publish completions/read points.
    @set:DataBoundSetter
    var projectId: String? = null
        set(value) {
            val normalized = value?.trim().orEmpty()
            require(GamApiJobPropertyDescriptor.validateProjectId(normalized) == null) {
                "GamAPI project ID must be a UUID"
            }
            field = normalized.lowercase().takeIf { it.isNotEmpty() }
        }

    init {
        require(GamApiJobPropertyDescriptor.validateBaseUrl(this.baseUrl, enabled) == null) {
            GamApiJobPropertyDescriptor.validateBaseUrl(this.baseUrl, enabled)!!
        }
        for ((name, iri) in listOf(
            "applicationIri" to this.applicationIri,
            "projectIri" to this.projectIri,
            "methodCoverageChallengeIri" to this.methodCoverageChallengeIri
        )) {
            require(GamApiJobPropertyDescriptor.validateIri(iri, enabled) == null) {
                "$name: ${GamApiJobPropertyDescriptor.validateIri(iri, enabled)}"
            }
        }
    }
}
