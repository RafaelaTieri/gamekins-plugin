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

package org.gamekins.challenge

import hudson.FilePath
import hudson.model.Run
import hudson.model.TaskListener
import org.gamekins.file.SourceFileDetails
import org.gamekins.gumTree.GumTree
import org.gamekins.util.Constants
import org.gamekins.util.JacocoUtil
import org.gamekins.util.JacocoUtil.replaceSpecialEntities
import org.jsoup.nodes.Element

/**
 * Specific [Challenge] to motivate the user to cover a random branch of a specific class.
 *
 * @author Philipp Straubinger
 * @since 0.6
 */
class BranchCoverageChallenge(data: Challenge.ChallengeGenerationData)
    : CoverageChallenge(data.selectedFile as SourceFileDetails, data.parameters.workspace) {

    private val currentCoveredBranches: Int
    private var lineContent: String = replaceSpecialEntities(data.line!!.text())
    private var lineNumber: Int = data.line!!.attr("id").substring(1).toInt()
    val maxCoveredBranches: Int
    private var solvedCoveredBranches: Int = 0
    private var sourceCode = generateCompilationUnit(details.parameters,
        "${details.packageName}.${details.fileName}", "${details.fileName}.${details.fileExtension}")

    init {
        codeSnippet = LineCoverageChallenge.createCodeSnippet(details, lineNumber,  data.parameters.workspace)
        val branches = branchCoverage(data.line!!)
        currentCoveredBranches = branches?.first ?: 0
        maxCoveredBranches = branches?.second ?: 1
    }

    override fun equals(other: Any?): Boolean {
        if (other == null) return false
        if (other !is BranchCoverageChallenge) return false
        return other.details.packageName == this.details.packageName
                && other.details.fileName == this.details.fileName
                && other.lineNumber == this.lineNumber
                && other.lineContent == this.lineContent
    }

    /**
     * Returns the maximum number of branches if the lines is fully covered.
     */
    fun getMaxCoveredBranchesIfFullyCovered(): Int {
        return if (solvedCoveredBranches == maxCoveredBranches) maxCoveredBranches else 0
    }

    override fun getName(): String {
        return "Branch Coverage"
    }

    override fun getScore(): Int {
        return 3
    }

    override fun getSnippet(): String {
        return codeSnippet.ifEmpty { "Code snippet is not available" }
    }

    override fun getToolTipText(): String {
        return "Line content: ${lineContent.trim()}"
    }

    override fun hashCode(): Int {
        var result = currentCoveredBranches
        result = 31 * result + lineContent.hashCode()
        result = 31 * result + lineNumber
        result = 31 * result + maxCoveredBranches
        result = 31 * result + solvedCoveredBranches
        return result
    }

    /**
     * Checks whether the [BranchCoverageChallenge] is solvable if the [run] was in the branch (taken from
     * [parameters]), where it has been generated. Its mapped condition and branch count must still exist.
     * The workspace is the folder with the code and execution rights, and the [listener] reports the events to the
     * console output of Jenkins.
     */
    override fun isSolvable(parameters: Constants.Parameters, run: Run<*, *>, listener: TaskListener): Boolean {
        if (details.parameters.branch != parameters.branch) return true
        if (!details.update(parameters).filesExists()) return false

        val mappedLine = GumTree.findMapping(sourceCode,
            "${details.packageName}.${details.fileName}",
            "${details.fileName}.${details.fileExtension}", lineNumber, parameters)
        if (mappedLine == 0) return false

        val jacocoSourceFile = JacocoUtil.calculateCurrentFilePath(parameters.workspace, details.jacocoSourceFile,
            details.parameters.remote)
        val jacocoCSVFile = JacocoUtil.calculateCurrentFilePath(parameters.workspace, details.jacocoCSVFile,
            details.parameters.remote)
        if (!jacocoSourceFile.exists() || !jacocoCSVFile.exists()) return true

        val document = JacocoUtil.generateDocument(jacocoSourceFile, jacocoCSVFile, listener) ?: return false

        val element = findLine(document, mappedLine) ?: return false
        // A fully covered line is still a valid target; checkSolved runs before checkSolvable.
        return branchCoverage(element)?.second == maxCoveredBranches
    }

    /**
     * The [BranchCoverageChallenge] is solved if at least one more branch of the line, according to the [details]
     * JaCoCo files, is covered. The workspace is the folder with the code and execution rights, and the [listener]
     * reports the events to the console output of Jenkins.
     */
    override fun isSolved(parameters: Constants.Parameters, run: Run<*, *>, listener: TaskListener): Boolean {
        if (details.parameters.branch != parameters.branch) return false
        details.update(parameters)
        if (!updateLine(parameters, parameters.workspace)) return false

        val jacocoSourceFile = JacocoUtil.getJacocoFileInMultiBranchProject(run, parameters,
            JacocoUtil.calculateCurrentFilePath(parameters.workspace, details.jacocoSourceFile,
                details.parameters.remote), details.parameters.branch)
        val jacocoCSVFile = JacocoUtil.getJacocoFileInMultiBranchProject(run, parameters,
            JacocoUtil.calculateCurrentFilePath(parameters.workspace, details.jacocoCSVFile,
                details.parameters.remote), details.parameters.branch)

        val document = JacocoUtil.generateDocument(jacocoSourceFile, jacocoCSVFile, listener) ?: return false

        val element = findLine(document, lineNumber) ?: return false
        return setSolved(element, jacocoCSVFile)
    }

    override fun isToolTip(): Boolean {
        return true
    }

    /**
     * Called by Jenkins after the object has been created from his XML representation. Used for data migration.
     */
    @Suppress("unused")
    private fun readResolve(): Any {
        if (sourceCode.isNullOrEmpty()) {
            sourceCode = generateCompilationUnit(details.parameters,
                "${details.packageName}.${details.fileName}", "${details.fileName}.${details.fileExtension}")
        }

        return this
    }

    /**
     * Checks whether the line [element] has more covered branches than during creation and sets the time and
     * coverage if solved.
     */
    private fun setSolved(element: Element, jacocoCSVFile: FilePath): Boolean {
        if (element.attr("class").split(' ').none { it == "fc" || it == "pc" }) return false
        val branches = branchCoverage(element) ?: return false
        if (branches.second != maxCoveredBranches || branches.first <= currentCoveredBranches) return false
        solvedCoveredBranches = branches.first
        if (getSolved() == 0L) super.setSolved(System.currentTimeMillis())
        solvedCoverage = JacocoUtil.getCoverageInPercentageFromJacoco(details.fileName, jacocoCSVFile)
        return true
    }

    override fun toString(): String {
        return ("Write a test to cover more branches (currently $currentCoveredBranches "
                + "of $maxCoveredBranches covered) of line " + "<b>" + lineNumber + "</b> in class <b>"
                + details.fileName + "</b> in package <b>" + details.packageName + "</b> (created for branch "
                + details.parameters.branch + ")")
    }

    /**
     * Updates [lineNumber], [lineContent], [sourceCode] and [codeSnippet] based on the GumTree implementation if
     * there was a change since the last build.
     */
    private fun updateLine(parameters: Constants.Parameters, workspace: FilePath): Boolean {
        val newLineNumber = GumTree.findMapping(sourceCode,
            "${details.packageName}.${details.fileName}",
            "${details.fileName}.${details.fileExtension}", lineNumber, parameters)
        if (newLineNumber == 0) return false
        val javaHtmlPath = JacocoUtil.calculateCurrentFilePath(
            workspace, details.jacocoSourceFile, details.parameters.remote
        )
        if (!javaHtmlPath.exists()) return false
        val element = findLine(JacocoUtil.generateDocument(javaHtmlPath), newLineNumber) ?: return false
        // Preserve the target's content; a mapped but edited/deleted condition is not coverage progress.
        lineNumber = newLineNumber
        lineContent = replaceSpecialEntities(element.text()).trim()
        codeSnippet = LineCoverageChallenge.createCodeSnippet(details, lineNumber, workspace)
        sourceCode = generateCompilationUnit(parameters,
            "${details.packageName}.${details.fileName}", "${details.fileName}.${details.fileExtension}")
        return true
    }

    private fun findLine(document: org.jsoup.nodes.Document, number: Int): Element? =
        listOf("fc", "pc", "nc").asSequence().flatMap { document.select("span.$it").asSequence() }
            .firstOrNull { it.attr("id") == "L$number" &&
                replaceSpecialEntities(it.text()).trim() == replaceSpecialEntities(lineContent).trim() }

    /** JaCoCo branch counters, independent of instruction coverage and HTML attribute order. */
    private fun branchCoverage(element: Element): kotlin.Pair<Int, Int>? {
        val title = element.attr("title").trim()
        val partial = Regex("(\\d+) of (\\d+) branches missed\\.").matchEntire(title)
        if (partial != null) {
            val missed = partial.groupValues[1].toIntOrNull() ?: return null
            val total = partial.groupValues[2].toIntOrNull() ?: return null
            if (total <= 0 || missed !in 0..total) return null
            return kotlin.Pair(total - missed, total)
        }
        val all = Regex("All (\\d+) branches (missed|covered)\\.").matchEntire(title) ?: return null
        val total = all.groupValues[1].toIntOrNull()?.takeIf { it > 0 } ?: return null
        return kotlin.Pair(if (all.groupValues[2] == "covered") total else 0, total)
    }
}
