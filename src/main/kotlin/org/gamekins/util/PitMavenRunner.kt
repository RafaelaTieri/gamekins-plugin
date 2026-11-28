package org.gamekins.util

import hudson.EnvVars
import hudson.FilePath
import hudson.Launcher
import hudson.model.TaskListener
import hudson.tasks.Maven
import hudson.util.ArgumentListBuilder
import java.io.ByteArrayOutputStream
import java.io.IOException

/** Build-scoped execution data; never serialized with challenge parameters. */
internal class PitExecutionContext(
    val launcher: Launcher,
    val environment: EnvVars,
    val installation: Maven.MavenInstallation? = null
)

internal object PitMavenRunner {
    /** Resolve on the workspace's node, rather than on the controller. */
    fun executable(workspace: FilePath, unix: Boolean, environment: Map<String, String>,
                   configured: String? = null, exists: (String) -> Boolean = { workspace.child(it).exists() }): String {
        if (configured != null) {
            if (exists(configured)) return configured
            throw IOException("Configured Maven executable does not exist: $configured")
        }
        val wrapper = if (unix) "mvnw" else "mvnw.cmd"
        if (exists(wrapper)) return workspace.child(wrapper).remote
        val names = if (unix) listOf("mvn") else listOf("mvn.cmd", "mvn.bat", "mvn.exe")
        val separator = if (unix) "/" else "\\"
        fun inDirectory(directory: String): String? = names.map { directory.trimEnd('/', '\\') + separator + it }
            .firstOrNull(exists)
        for (key in listOf("MAVEN_HOME", "M2_HOME")) {
            environment.entries.firstOrNull { it.key.equals(key, true) }?.value?.takeIf { it.isNotBlank() }
                ?.let { inDirectory(it + separator + "bin") }?.let { return it }
        }
        val path = environment.entries.firstOrNull { it.key.equals("PATH", true) }?.value.orEmpty()
        for (directory in path.split(if (unix) ':' else ';').filter { it.isNotBlank() }) {
            inDirectory(directory.trim('"'))?.let { return it }
        }
        throw IOException("Maven not found on workspace node: configure a Jenkins Maven installation, " +
            "provide $wrapper, or set MAVEN_HOME/PATH in the build environment")
    }

    fun command(executable: String, unix: Boolean): ArgumentListBuilder {
        // sh also permits wrappers checked out without an executable bit.
        val args = ArgumentListBuilder()
        if (unix && executable.endsWith("/mvnw")) args.add("sh")
        args.add(executable, "-B", "pitest:mutationCoverage")
        return if (unix) args else args.toWindowsCommand()
    }

    fun execute(parameters: Constants.Parameters, listener: TaskListener): Boolean {
        val workspace = parameters.workspace
        val context = parameters.pitExecution
        val launcher = context?.launcher ?: workspace.createLauncher(listener)
        val environment = EnvVars(context?.environment ?: workspace.toComputer()?.environment
            ?: if (workspace.isRemote) throw IOException("Cannot obtain Maven environment from the workspace node")
            else EnvVars.masterEnvVars)
        var installation = context?.installation
        if (installation != null) {
            workspace.toComputer()?.node?.let { installation = installation!!.forNode(it, listener) }
            installation = installation!!.forEnvironment(environment)
            installation!!.buildEnvVars(environment)
        }
        val configured = installation?.getExecutable(launcher)
        if (installation != null && configured == null) throw IOException("Configured Maven installation has no executable")
        val executable = executable(workspace, launcher.isUnix, environment, configured)
        listener.logger.println("[Gamekins] Running PIT with $executable in ${workspace.remote}")
        val output = ByteArrayOutputStream()
        try {
            val process = launcher.launch().cmds(command(executable, launcher.isUnix)).envs(environment)
                .pwd(workspace).stdout(output).stderr(output).start()
            val exit = try { process.join() } catch (e: InterruptedException) {
                try { process.kill() } catch (kill: Exception) { e.addSuppressed(kill) }
                throw e
            }
            listener.logger.println("[Gamekins] PIT Maven exit code: $exit")
            if (parameters.showPitOutput || exit != 0) listener.logger.print(output.toString())
            return exit == 0
        } catch (e: Exception) {
            listener.logger.print(output.toString())
            listener.logger.println("[Gamekins] PIT process failed: ${e.message}")
            throw e
        }
    }
}
