package org.gamekins.gamirecord

import hudson.model.Job
import hudson.model.JobProperty
import org.kohsuke.stapler.DataBoundConstructor
import org.kohsuke.stapler.DataBoundSetter

/**
 * Per-job integration settings, persisted by Jenkins in the job's config.xml.
 * Absence of this property, as in existing jobs, means the integration is disabled.
 * This property does not change challenge processing or send statements.
 */
class GamiRecordJobProperty @DataBoundConstructor constructor(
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
        set(value) { field = normalizeChallengeIri(value, GamiRecordChallengeType.CLASS_COVERAGE) }

    @set:DataBoundSetter
    var lineCoverageChallengeIri: String? = null
        set(value) { field = normalizeChallengeIri(value, GamiRecordChallengeType.LINE_COVERAGE) }

    @set:DataBoundSetter
    var branchCoverageChallengeIri: String? = null
        set(value) { field = normalizeChallengeIri(value, GamiRecordChallengeType.BRANCH_COVERAGE) }

    @set:DataBoundSetter
    var testChallengeIri: String? = null
        set(value) { field = normalizeChallengeIri(value, GamiRecordChallengeType.TEST) }

    @set:DataBoundSetter
    var buildChallengeIri: String? = null
        set(value) { field = normalizeChallengeIri(value, GamiRecordChallengeType.BUILD) }

    @set:DataBoundSetter
    var mutationChallengeIri: String? = null
        set(value) { field = normalizeChallengeIri(value, GamiRecordChallengeType.MUTATION) }

    fun challengeIri(type: GamiRecordChallengeType): String = when (type) {
        GamiRecordChallengeType.METHOD_COVERAGE -> methodCoverageChallengeIri
        GamiRecordChallengeType.MUTATION -> mutationChallengeIri.orEmpty()
        GamiRecordChallengeType.BUILD -> buildChallengeIri.orEmpty()
        GamiRecordChallengeType.TEST -> testChallengeIri.orEmpty()
        GamiRecordChallengeType.BRANCH_COVERAGE -> branchCoverageChallengeIri.orEmpty()
        GamiRecordChallengeType.CLASS_COVERAGE -> classCoverageChallengeIri.orEmpty()
        GamiRecordChallengeType.LINE_COVERAGE -> lineCoverageChallengeIri.orEmpty()
    }

    internal fun validChallengeIri(type: GamiRecordChallengeType, iri: String): Boolean =
        iri.isNotBlank() && GamiRecordJobPropertyDescriptor.validateIri(iri, true) == null &&
            (type == GamiRecordChallengeType.METHOD_COVERAGE ||
                iri !in listOf(applicationIri, projectIri, "https://github.com/RafaelaTieri/GamiRecord/xapi/activity-types/challenge") &&
                GamiRecordChallengeType.values().none { it != type && challengeIri(it) == iri })

    private fun normalizeChallengeIri(value: String?, type: GamiRecordChallengeType): String? {
        val iri = value?.trim().orEmpty()
        require(iri.isEmpty() || GamiRecordJobPropertyDescriptor.validateIri(iri, true) == null) {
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
            require(GamiRecordJobPropertyDescriptor.validateProjectId(normalized) == null) {
                "GamiRecord project ID must be a UUID"
            }
            field = normalized.lowercase().takeIf { it.isNotEmpty() }
        }

    init {
        require(GamiRecordJobPropertyDescriptor.validateBaseUrl(this.baseUrl, enabled) == null) {
            GamiRecordJobPropertyDescriptor.validateBaseUrl(this.baseUrl, enabled)!!
        }
        for ((name, iri) in listOf(
            "applicationIri" to this.applicationIri,
            "projectIri" to this.projectIri,
            "methodCoverageChallengeIri" to this.methodCoverageChallengeIri
        )) {
            require(GamiRecordJobPropertyDescriptor.validateIri(iri, enabled) == null) {
                "$name: ${GamiRecordJobPropertyDescriptor.validateIri(iri, enabled)}"
            }
        }
    }
}
