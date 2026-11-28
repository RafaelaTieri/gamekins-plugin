package org.gamekins.util

import hudson.EnvVars
import hudson.FilePath
import hudson.Launcher
import hudson.model.TaskListener
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.just
import io.mockk.Runs
import org.gamekins.file.SourceFileDetails
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.PrintStream
import java.nio.file.Files

class PitMavenRunnerTest : FeatureSpec({
    feature("Maven resolution on the target operating system") {
        val workspace = FilePath(null, "workspace")
        scenario("Windows prefers an explicitly configured tool, then wrapper, homes and PATH") {
            val files = setOf("C:\\Maven Tool\\bin\\mvn.cmd", "mvnw.cmd", "C:\\path\\mvn.cmd")
            PitMavenRunner.executable(workspace, false, emptyMap(), "C:\\Maven Tool\\bin\\mvn.cmd", files::contains) shouldBe
                "C:\\Maven Tool\\bin\\mvn.cmd"
            PitMavenRunner.executable(workspace, false, emptyMap(), exists = files::contains) shouldBe workspace.child("mvnw.cmd").remote
            PitMavenRunner.executable(workspace, false, mapOf("Path" to "C:\\none;C:\\path"),
                exists = { it == "C:\\path\\mvn.cmd" }) shouldBe "C:\\path\\mvn.cmd"
            PitMavenRunner.executable(workspace, false, mapOf("MAVEN_HOME" to "C:\\Maven Tool", "PATH" to "C:\\path"),
                exists = { it != "mvnw.cmd" && files.contains(it) }) shouldBe "C:\\Maven Tool\\bin\\mvn.cmd"
        }
        scenario("Unix selects wrapper, Maven home or PATH without Windows suffixes") {
            PitMavenRunner.executable(workspace, true, emptyMap(), exists = { it == "mvnw" }) shouldBe workspace.child("mvnw").remote
            PitMavenRunner.executable(workspace, true, mapOf("M2_HOME" to "/opt/maven", "PATH" to "/usr/bin"),
                exists = { it == "/opt/maven/bin/mvn" || it == "/usr/bin/mvn" }) shouldBe "/opt/maven/bin/mvn"
            PitMavenRunner.executable(workspace, true, mapOf("PATH" to "/missing:/usr/bin"),
                exists = { it == "/usr/bin/mvn" }) shouldBe "/usr/bin/mvn"
        }
        scenario("Missing tools fail explicitly instead of attempting the controller's mvn") {
            shouldThrow<IOException> { PitMavenRunner.executable(workspace, false, emptyMap(), exists = { false }) }
                .message.orEmpty() shouldContain "Maven not found"
            shouldThrow<IOException> { PitMavenRunner.executable(workspace, true, emptyMap(), "/bad/mvn", { false }) }
        }
        scenario("Windows scripts use cmd and Unix uses an argument array") {
            val windows = PitMavenRunner.command("C:\\Maven Tool\\bin\\mvn.cmd", false).toList()
            windows.first().lowercase() shouldBe "cmd.exe"
            windows.joinToString(" ") shouldContain "Maven Tool"
            windows.joinToString(" ") shouldContain "pitest:mutationCoverage"
            PitMavenRunner.command("/opt/maven/bin/mvn", true).toList() shouldBe
                listOf("/opt/maven/bin/mvn", "-B", "pitest:mutationCoverage")
            PitMavenRunner.command("/tmp/work space/mvnw", true).toList() shouldBe
                listOf("sh", "/tmp/work space/mvnw", "-B", "pitest:mutationCoverage")
        }
    }

    feature("PIT failures always restore the original POM") {
        scenario("Missing POM or missing plugin section does not start a process or change files") {
            val directory = Files.createTempDirectory("gamekins-no-pom-").toFile()
            try {
                val parameters = Constants.Parameters(workspace = FilePath(directory))
                val details = mockk<SourceFileDetails>()
                every { details.packageName } returns "example"
                every { details.fileName } returns "Subject"
                var calls = 0
                val run = { calls++; true }
                MutationUtil.executePITWithRunner(details, parameters, TaskListener.NULL, run) shouldBe false
                val original = "<project><artifactId>sample</artifactId></project>"
                directory.resolve("pom.xml").writeText(original)
                shouldThrow<IOException> { MutationUtil.executePITWithRunner(details, parameters, TaskListener.NULL, run) }
                calls shouldBe 0
                directory.resolve("pom.xml").readText() shouldBe original
            } finally { directory.deleteRecursively() }
        }
        for (outcome in listOf("success", "nonzero", "start failure", "interrupted")) {
            scenario("Restore byte-for-byte after $outcome") {
                val directory = Files.createTempDirectory("gamekins-pit-").toFile()
                try {
                    val original = "<!-- original -->\r\n<project><build><plugins></plugins></build></project>\r\n".toByteArray()
                    directory.resolve("pom.xml").writeBytes(original)
                    val parameters = Constants.Parameters(workspace = FilePath(directory), pitConfiguration =
                        "<plugin><groupId>org.pitest</groupId><artifactId>pitest-maven</artifactId><target>{package}.{class}</target></plugin>")
                    val details = mockk<SourceFileDetails>()
                    every { details.packageName } returns "example"
                    every { details.fileName } returns "Subject"
                    var calls = 0
                    val run = {
                        calls++
                        directory.resolve("pom.xml").readText() shouldContain "example.Subject"
                        when (outcome) {
                            "start failure" -> throw IOException("Cannot start process")
                            "interrupted" -> throw InterruptedException("cancelled")
                            else -> outcome == "success"
                        }
                    }
                    when (outcome) {
                        "start failure" -> shouldThrow<IOException> { MutationUtil.executePITWithRunner(details, parameters, TaskListener.NULL, run) }
                        "interrupted" -> shouldThrow<InterruptedException> { MutationUtil.executePITWithRunner(details, parameters, TaskListener.NULL, run) }
                        else -> MutationUtil.executePITWithRunner(details, parameters, TaskListener.NULL, run) shouldBe (outcome == "success")
                    }
                    calls shouldBe 1
                    directory.resolve("pom.xml").readBytes().toList() shouldBe original.toList()
                } finally { directory.deleteRecursively() }
            }
        }
        scenario("The real local Launcher executes a wrapper in a path with spaces and checks the exit code") {
            val directory = Files.createTempDirectory("gamekins pit process ").toFile()
            try {
                val unix = !System.getProperty("os.name").startsWith("Windows")
                val wrapper = directory.resolve(if (unix) "mvnw" else "mvnw.cmd")
                val buffer = ByteArrayOutputStream()
                val listener = object : TaskListener { override fun getLogger() = PrintStream(buffer) }
                val parameters = Constants.Parameters(workspace = FilePath(directory))
                parameters.pitExecution = PitExecutionContext(Launcher.LocalLauncher(listener), EnvVars())
                val original = "<project><build><plugins></plugins></build></project>\r\n".toByteArray()
                directory.resolve("pom.xml").writeBytes(original)
                val details = mockk<SourceFileDetails>()
                every { details.packageName } returns "example"
                every { details.fileName } returns "Subject"
                for (exit in listOf(0, 7)) {
                    wrapper.writeText(if (unix) "#!/bin/sh\necho stdout-marker\necho stderr-marker >&2\nexit $exit\n"
                        else "@echo off\r\necho stdout-marker\r\necho stderr-marker 1>&2\r\nexit /b $exit\r\n")
                    parameters.showPitOutput = true
                    MutationUtil.executePIT(details, parameters, listener) shouldBe (exit == 0)
                    directory.resolve("pom.xml").readBytes().toList() shouldBe original.toList()
                }
                buffer.toString() shouldContain "stdout-marker"
                buffer.toString() shouldContain "stderr-marker"
                buffer.toString() shouldContain "exit code: 7"
            } finally { directory.deleteRecursively() }
        }
        scenario("A configured Jenkins Maven installation wins over a workspace wrapper") {
            val directory = Files.createTempDirectory("gamekins configured tool ").toFile()
            try {
                val unix = !System.getProperty("os.name").startsWith("Windows")
                val tool = directory.resolve(if (unix) "configured-mvn" else "configured-mvn.cmd")
                tool.writeText(if (unix) "#!/bin/sh\necho configured-tool\nexit 0\n"
                    else "@echo off\r\necho configured-tool\r\nexit /b 0\r\n")
                if (unix) tool.setExecutable(true)
                directory.resolve(if (unix) "mvnw" else "mvnw.cmd").writeText("must not execute")
                val installation = mockk<hudson.tasks.Maven.MavenInstallation>()
                every { installation.forEnvironment(any()) } returns installation
                every { installation.forNode(any(), any()) } returns installation
                every { installation.buildEnvVars(any()) } just Runs
                every { installation.getExecutable(any()) } returns tool.absolutePath
                val buffer = ByteArrayOutputStream()
                val listener = object : TaskListener { override fun getLogger() = PrintStream(buffer) }
                val parameters = Constants.Parameters(workspace = FilePath(directory), showPitOutput = true)
                parameters.pitExecution = PitExecutionContext(Launcher.LocalLauncher(listener), EnvVars(), installation)
                PitMavenRunner.execute(parameters, listener) shouldBe true
                buffer.toString() shouldContain "configured-tool"
                // A broken explicit installation must not silently select another Maven version.
                every { installation.getExecutable(any()) } returns directory.resolve("missing-mvn").absolutePath
                shouldThrow<IOException> { PitMavenRunner.execute(parameters, listener) }
            } finally { directory.deleteRecursively() }
        }
    }
})
