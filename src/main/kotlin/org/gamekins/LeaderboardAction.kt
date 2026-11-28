/*
 * Copyright 2023 Gamekins contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at

 * http://www.apache.org/licenses/LICENSE-2.0

 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.gamekins

import hudson.model.*
import org.gamekins.util.ActionUtil
import org.gamekins.util.PropertyUtil
import org.gamekins.gamirecord.GamiRecordJobProperty
import org.gamekins.gamirecord.GamiRecordPointsReader
import org.gamekins.gamirecord.GamiRecordRankingReader
import hudson.util.HttpResponses
import org.kohsuke.stapler.HttpResponse
import org.kohsuke.stapler.QueryParameter
import org.kohsuke.stapler.StaplerProxy

/**
 * Represents the Leaderboard displayed in the side panel of the job. Used to send the data to the Jetty server.
 *
 * @author Philipp Straubinger
 * @since 0.1
 */
class LeaderboardAction(val job: AbstractItem) : ProminentProjectAction, StaplerProxy {

    data class Participant(val name: String, val url: String, val team: String)

    /** Operational directory only: no local score, achievement count or inferred ranking. */
    fun getParticipants(): List<Participant> {
        job.checkPermission(Item.READ)
        return User.getAll().filter { PropertyUtil.realUser(it) }.mapNotNull { user ->
            val property = user.getProperty(GameUserProperty::class.java)
            if (property?.isParticipating(job.fullName) == true) {
                Participant(user.fullName, user.url, property.getTeamName(job.fullName))
            } else null
        }.sortedBy { it.name.lowercase() }
    }

    fun getGamiRecordEnabled(): Boolean {
        job.checkPermission(Item.READ)
        return (job as? Job<*, *>)?.getProperty(GamiRecordJobProperty::class.java)?.enabled == true
    }

    /** AJAX read on the existing leaderboard. Never expose mailbox addresses to the browser. */
    fun doGamiRecordPoints(@QueryParameter userId: String?): HttpResponse {
        job.checkPermission(Item.READ)
        val configuredJob = job as? Job<*, *>
        val result = if (configuredJob == null || !getGamiRecordEnabled()) {
            GamiRecordPointsReader.Result(GamiRecordPointsReader.State.DISABLED)
        } else {
            val user = userId?.takeIf { it.isNotBlank() }?.let { User.getById(it, false) }
            if (user?.getProperty(GameUserProperty::class.java)?.isParticipating(job.fullName) != true) {
                GamiRecordPointsReader.Result(GamiRecordPointsReader.State.NOT_PARTICIPANT)
            } else GamiRecordPointsReader.shared.read(configuredJob, user)
        }
        return HttpResponses.okJSON(mapOf("state" to result.state.name, "text" to result.text))
    }

    fun doGamiRecordRanking(): HttpResponse {
        job.checkPermission(Item.READ)
        val result = (job as? Job<*, *>)?.let { GamiRecordRankingReader.shared.read(it) }
            ?: GamiRecordRankingReader.Result(GamiRecordRankingReader.State.DISABLED)
        return HttpResponses.okJSON(mapOf(
            "state" to result.state.name, "text" to result.text,
            "entries" to result.entries.map { mapOf("position" to it.position, "name" to it.name, "points" to it.points) }
        ))
    }

    override fun getDisplayName(): String {
        return "Leaderboard"
    }

    override fun getIconFileName(): String {
        return "/plugin/gamekins/icons/leaderboard.png"
    }

    override fun getTarget(): Any {
        this.job.checkPermission(Job.READ)
        return this
    }

    /**
     * Returns the details of all teams of the current project.
     */
    @Deprecated("Local team ranking retired; GamiRecord has no team ranking contract")
    fun getTeamDetails(): List<ActionUtil.TeamDetails> {
        job.checkPermission(Item.READ)
        return ActionUtil.getTeamDetails(job)
    }

    override fun getUrlName(): String {
        return "leaderboard"
    }

    /**
     * Returns the details of all users participating in the current project.
     */
    @Deprecated("Local ranking retired; use GamiRecord or the operational participant directory")
    fun getUserDetails(): List<ActionUtil.UserDetails> {
        job.checkPermission(Item.READ)
        return ActionUtil.getUserDetails(job)
    }

    fun getHasTeams(): Boolean {
        return getParticipants().any { it.team.isNotBlank() }
    }
}
