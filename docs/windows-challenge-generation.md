# Challenge generation and PIT on Windows

Scope: repair generation only. Challenge completion predicates, rewards, xAPI identities,
snapshots, pending-event files and GamAPI transport are unchanged. No historical Dummy
instances are migrated or deleted by this change.

## Diagnosis

`MutationUtil.executePIT` launched `ProcessBuilder("mvn", ...)` on the controller. On
Windows the Maven entry point is normally `mvn.cmd`; a batch script needs the command
interpreter. The process neither used the Freestyle Maven tool installation nor the
build/agent environment. A successful Jenkins Maven build therefore did not imply that
this separate controller process could start Maven. A Windows service can also have a
different PATH from an interactive terminal, particularly after environment changes.
The old process working directory was a controller-local interpretation of the workspace.

The old implementation looked for `BUILD FAILURE` in output instead of checking the
process exit code. Its early failure return and process-start exceptions bypassed POM
restoration.

`generateUniqueChallenge` inserted and counted its Dummy sentinel after exhausted
generation or duplicate attempts. `generateNewChallenges` also inserted a Dummy for
users without changed files. `PublisherUtil.checkUser` subsequently saved user state,
making these placeholders persistent. A third insertion path existed in
`ActionUtil.generateChallengeAfterRejection` when no changed files were found.
Store and Reject deliberately reject `DummyChallenge` with `STORE_DUMMY`/`REJECT_DUMMY`;
the resulting placeholders could not be managed as ordinary challenges through those
endpoints. These endpoint guards remain intact for historical data.

## Execution and generation behavior

- Freestyle publication passes the first Maven build step's selected installation,
  launcher and effective build environment. Pipeline publication passes its launcher
  and environment. This context is transient, is cleared in `finally` after publication,
  and is not written to user snapshots or retained by active challenges.
- Resolution order: explicit Jenkins Maven installation (adapted for the node and
  environment), workspace `mvnw.cmd`/`mvnw`, MAVEN_HOME/M2_HOME, then the agent/build PATH.
  An invalid explicit installation fails visibly instead of silently choosing another
  version. No developer-specific absolute path is compiled into the plugin.
- Jenkins Launcher starts the command on the workspace node with that workspace as cwd.
  Windows uses Jenkins `ArgumentListBuilder.toWindowsCommand()` for cmd quoting and
  exit propagation; Unix uses arguments directly (a wrapper is launched with `sh`).
- stdout and stderr are captured. Exit code is always logged; output is logged on
  failure or when Show PIT Output is enabled. Start errors include the exception.
- Original POM bytes are restored in `finally` after success, nonzero exit, startup
  failure and interruption. Restoration errors are logged and propagated (or attached
  as suppressed exceptions). Concurrent Gamekins PIT calls for the same workspace are
  serialized within this controller. Cancellation attempts to kill the process before
  cleanup; a kill failure is attached to the interruption exception.
- Dummy remains a compatibility sentinel of `generateChallenge`; active-list insertion
  and `ChallengeGeneratedEvent` now require a real unique challenge. No changed files,
  no eligible types and exhausted uniqueness return zero, and remaining empty slots are
  not retried in the same generation call. Store/Reject replacement reports a generated
  challenge only if at least one was actually added.
- Within a generation search, each file/type pair is tried at most once. A file without
  surviving mutants remains available for a different type (for example test count).
  The original bounds of five generation attempts and three uniqueness attempts remain;
  reaching a bound is not proof that the entire project has no possible challenges.
- Fully covered source files are excluded from coverage types before weighted selection.
  Zero positive weights also mean no candidate, rather than a random-bound exception.
  Coverage of 100% does **not** rule out mutation, test-count or other eligible types.
  A successful PIT run with no surviving mutants means no mutation candidate; a missing
  executable or failed PIT run is a process/infrastructure problem, with distinct logs.

## Limits and manual validation after restart

This is not a distributed filesystem transaction. JVM termination, agent disconnection,
disk failure or an unrelated process modifying the same POM can prevent restoration.
Use Jenkins workspace isolation; the lock does not coordinate external builds or other
controllers. Restoration failures require inspecting/restoring the workspace POM before
another run. No durable recovery journal or historical-data migration was introduced.

The existing PIT configuration insertion and root-workspace `pom.xml` convention remain.
A conventional build/plugins section is required; missing injection now fails explicitly
instead of running PIT with an unmodified POM. Custom Maven settings, private repository
options, custom POM locations and multiple Maven build steps are not replayed from a
Freestyle step: this change reuses the selected tool and environment, not every step
option. UI-driven replacement outside a build has no build execution context and resolves
from its workspace/wrapper/node environment. Existing remote-workspace reconstruction
outside a build is unchanged. No Maven/PIT artifact download or actual mutation build is
part of the automated regression. Native Unix/macOS execution still needs CI on that OS;
resolution and command construction are tested for both OS families.
PIT itself uses the remote Launcher; broader pre-existing JaCoCo file handling on remote
agents has not been validated in this task. Historical Dummy reevaluation by the original
completion checks is unchanged; this patch adds no automatic cleanup or migration.

After stopping Maven HPI normally, restart it with the updated compiled plugin; editing
classes does not replace classes already loaded in the running JVM. Without changing
production configuration, confirm the existing Maven installation or wrapper is available
to the account running Jenkins. In a separately authorized build, inspect `Running PIT
with ... in ...`, the exit code, both output streams on failure, and the final POM diff.
Check that failure/no candidates leaves no **new** Dummy in active challenges and that
valid active/completed/stored/rejected data remains. With 100% coverage, absence of a new
coverage challenge is expected. Do not remove old user data automatically. This task did
not restart Jenkins, run E2E, edit the demo repository or contact GamAPI/Ralph.

## Regression coverage

`PitMavenRunnerTest`: Windows and Unix tool/wrapper/home/PATH resolution, missing tools,
Windows quoting, Unix argument arrays, real temporary native scripts in paths containing
spaces, stdout/stderr and exit codes, configured-tool priority, POM restoration on success,
failed process, IOException and interruption.

`ChallengeGenerationFailureTest`: successful generation, transient Dummy rejection,
infrastructure failure, bounded duplicate exhaustion, preservation of historical Dummy and
real states, 100% coverage, no positive weights, mutation eligibility and replacement after
Store/Reject. Existing `ActionUtilTest` and `LocalRewardCharacterizationTest` expectations
were updated only for the intentionally removed placeholder-generation behavior.

Test commands and final results are recorded in the accompanying delivery report and
`target/windows-generation-*.log`. The broad run explicitly excludes
`GamApiCompletionRecorderTest`, whose scheduled build and real-service URL are outside
this task's permitted scope.


## Results (27 November 2026)

`mvn -DskipTests compile` passed. The final `mvn test` selection recompiles the final
sources and ran 16 affected suites: **301 passed, 4 pre-existing skips, 0 failures/errors**
(305 testcase nodes in XML). All **21 new cases** passed.

The broad command `mvn '-Dtest=*,!GamApiCompletionRecorderTest' '-Djacoco.skip=true' test`
ran 68 suites: 906 passed, 7 pre-existing skips and one error in the new test fixture's
default `User.getAll()` lookup. This was a fixture isolation error, fixed and verified in
the final rerun. Latest per-suite reports across both runs total **910 passed, 7 skipped,
0 failures/errors**; this is a consolidation, not a second full run. No production failures
were detected. Full commands, scope, hashes and per-suite results are in
[evidence/windows-challenge-generation-tests.json](evidence/windows-challenge-generation-tests.json).

Only five existing production files changed, plus the new PIT runner. All existing
GamAPI production files, `GameUserProperty`, `PublisherUtil`, `GameJobProperty` and the
Method Coverage v1 golden fixture remain identical to their pre-task contents. Existing
Store/Reject guards and completion predicates were not changed. No commit was created.
