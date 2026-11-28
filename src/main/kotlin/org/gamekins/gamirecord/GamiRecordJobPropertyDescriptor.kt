package org.gamekins.gamirecord

import hudson.Extension
import hudson.maven.AbstractMavenProject
import hudson.model.Descriptor.FormException
import hudson.model.FreeStyleProject
import hudson.model.Job
import hudson.model.JobPropertyDescriptor
import hudson.util.FormValidation
import net.sf.json.JSONObject
import org.jenkinsci.Symbol
import org.jenkinsci.plugins.workflow.job.WorkflowJob
import org.kohsuke.stapler.QueryParameter
import org.kohsuke.stapler.StaplerRequest
import java.net.URI
import java.net.URISyntaxException

@Extension
@Symbol("gamiRecordIntegration")
class GamiRecordJobPropertyDescriptor : JobPropertyDescriptor(GamiRecordJobProperty::class.java) {

    override fun getDisplayName(): String = "Gamekins - GamiRecord"

    override fun isApplicable(jobType: Class<out Job<*, *>?>): Boolean =
        jobType == FreeStyleProject::class.java || jobType == WorkflowJob::class.java ||
                AbstractMavenProject::class.java.isAssignableFrom(jobType)

    override fun newInstance(req: StaplerRequest?, formData: JSONObject): GamiRecordJobProperty {
        try {
            return GamiRecordJobProperty(
                formData.optBoolean("enabled", false),
                formData.optString("baseUrl"),
                formData.optString("applicationIri"),
                formData.optString("projectIri"),
                formData.optString("methodCoverageChallengeIri")
            ).also {
                it.projectId = formData.optString("projectId")
                it.branchCoverageChallengeIri = formData.optString("branchCoverageChallengeIri")
                it.testChallengeIri = formData.optString("testChallengeIri")
                it.buildChallengeIri = formData.optString("buildChallengeIri")
                it.mutationChallengeIri = formData.optString("mutationChallengeIri")
                it.classCoverageChallengeIri = formData.optString("classCoverageChallengeIri")
                it.lineCoverageChallengeIri = formData.optString("lineCoverageChallengeIri")
            }
        } catch (e: IllegalArgumentException) {
            // Enforce validation when saving, including submissions that bypass UI checks.
            throw FormException(e.message ?: "Invalid GamiRecord configuration", "gamiRecordIntegration")
        }
    }

    fun doCheckBaseUrl(@QueryParameter value: String?, @QueryParameter enabled: Boolean): FormValidation =
        validation(validateBaseUrl(value?.trim().orEmpty(), enabled))

    fun doCheckApplicationIri(@QueryParameter value: String?, @QueryParameter enabled: Boolean): FormValidation =
        validation(validateIri(value?.trim().orEmpty(), enabled))

    fun doCheckProjectIri(@QueryParameter value: String?, @QueryParameter enabled: Boolean): FormValidation =
        validation(validateIri(value?.trim().orEmpty(), enabled))

    fun doCheckProjectId(@QueryParameter value: String?): FormValidation =
        validation(validateProjectId(value?.trim().orEmpty()))

    fun doCheckMethodCoverageChallengeIri(
        @QueryParameter value: String?, @QueryParameter enabled: Boolean
    ): FormValidation = validation(validateIri(value?.trim().orEmpty(), enabled))

    fun doCheckClassCoverageChallengeIri(@QueryParameter value: String?): FormValidation =
        validation(value?.trim()?.takeIf { it.isNotEmpty() }?.let { validateIri(it, true) })

    fun doCheckLineCoverageChallengeIri(@QueryParameter value: String?): FormValidation =
        validation(value?.trim()?.takeIf { it.isNotEmpty() }?.let { validateIri(it, true) })

    fun doCheckBranchCoverageChallengeIri(@QueryParameter value: String?): FormValidation =
        validation(value?.trim()?.takeIf { it.isNotEmpty() }?.let { validateIri(it, true) })

    fun doCheckTestChallengeIri(@QueryParameter value: String?): FormValidation =
        validation(value?.trim()?.takeIf { it.isNotEmpty() }?.let { validateIri(it, true) })

    fun doCheckBuildChallengeIri(@QueryParameter value: String?): FormValidation =
        validation(value?.trim()?.takeIf { it.isNotEmpty() }?.let { validateIri(it, true) })

    fun doCheckMutationChallengeIri(@QueryParameter value: String?): FormValidation =
        validation(value?.trim()?.takeIf { it.isNotEmpty() }?.let { validateIri(it, true) })

    private fun validation(error: String?): FormValidation =
        if (error == null) FormValidation.ok() else FormValidation.error(error)

    companion object {
        internal fun validateProjectId(value: String): String? =
            if (value.isEmpty() || value.matches(Regex(
                    "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"))) null
            else "GamiRecord project ID must be a UUID (not the project IRI)"

        internal fun validateBaseUrl(value: String, enabled: Boolean): String? {
            val uri = parse(value)
            // Never persist credentials in a URL, even while the integration is disabled.
            if (uri?.rawAuthority?.contains('@') == true) {
                return "Do not include credentials in the GamiRecord URL"
            }
            if (!enabled) return null
            if (uri == null || uri.scheme?.lowercase() !in listOf("http", "https") ||
                uri.host.isNullOrBlank() || uri.port !in -1..65535 ||
                uri.rawQuery != null || uri.rawFragment != null) {
                return "GamiRecord base URL must be an absolute HTTP(S) URL without credentials, query or fragment"
            }
            return null
        }

        internal fun validateIri(value: String, enabled: Boolean): String? {
            val uri = parse(value)
            if (uri?.rawAuthority?.contains('@') == true) {
                return "Do not include credentials in an activity IRI"
            }
            if (!enabled) return null
            return if (uri == null || !uri.isAbsolute) "Activity IRI must be absolute" else null
        }

        private fun parse(value: String): URI? = try {
            URI(value)
        } catch (e: URISyntaxException) {
            null
        }
    }
}
