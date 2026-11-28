package org.gamekins.gamapi

import org.gamekins.challenge.Challenge
import org.gamekins.challenge.MutationChallenge
import org.gamekins.challenge.BuildChallenge
import org.gamekins.challenge.TestChallenge
import org.gamekins.challenge.BranchCoverageChallenge
import org.gamekins.challenge.ClassCoverageChallenge
import org.gamekins.challenge.MethodCoverageChallenge
import org.gamekins.challenge.LineCoverageChallenge

/** Stable internal keys; only configured activity IRIs are sent to GamAPI. */
enum class GamApiChallengeType {
    METHOD_COVERAGE, CLASS_COVERAGE, LINE_COVERAGE, BRANCH_COVERAGE, TEST, BUILD, MUTATION;

    companion object {
        fun of(challenge: Challenge): GamApiChallengeType? = when (challenge) {
            is MethodCoverageChallenge -> METHOD_COVERAGE
            is ClassCoverageChallenge -> CLASS_COVERAGE
            is LineCoverageChallenge -> LINE_COVERAGE
            is BranchCoverageChallenge -> BRANCH_COVERAGE
            is TestChallenge -> TEST
            is BuildChallenge -> BUILD
            is MutationChallenge -> MUTATION
            else -> null
        }
    }
}
