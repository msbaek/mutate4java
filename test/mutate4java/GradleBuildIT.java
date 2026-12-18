package mutate4java;

import mutate4java.coverage.*;
import mutate4java.exec.*;
import mutate4java.model.*;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Runs a real Gradle executable against temporary projects. Skipped when `gradle` is not on PATH.
 */
class GradleBuildIT {

    @BeforeAll
    static void requireGradle() throws Exception {
        Process probe;
        try {
            probe = new ProcessBuilder("gradle", "--version").redirectErrorStream(true).start();
        } catch (IOException ex) {
            probe = null;
        }
        assumeTrue(probe != null && probe.waitFor() == 0, "gradle is not available on PATH");
    }

    @Test
    void generatesCoverageForSingleProjectBuild() throws Exception {
        Path projectRoot = GradleProjectFactory.singleProject("gradle-coverage");

        CoverageRun run = new CoverageRunner(new ProcessCommandExecutor()).generateCoverage(projectRoot, false);

        assertEquals(0, run.baseline().exitCode(), run.baseline().output());
        assertTrue(run.reportAvailable());
        assertTrue(run.report().covers("demo/Sample.java", 5));
    }

    @Test
    void generatesCoverageForSubprojectOfMultiProjectBuild() throws Exception {
        Path buildRoot = GradleProjectFactory.multiProject("gradle-multi-coverage");

        CoverageRun run = new CoverageRunner(new ProcessCommandExecutor())
                .generateCoverage(buildRoot.resolve("app"), false);

        assertEquals(0, run.baseline().exitCode(), run.baseline().output());
        assertTrue(run.reportAvailable());
        assertTrue(run.report().covers("demo/Sample.java", 5));
    }

    @Test
    void defaultTestCommandRunsGradleTestsAndReportsFailures() throws Exception {
        Path projectRoot = GradleProjectFactory.singleProject("gradle-tests");
        ProcessTestCommandExecutor executor = new ProcessTestCommandExecutor();

        TestRun green = executor.runTests(projectRoot, 0);
        Files.writeString(projectRoot.resolve("src/main/java/demo/Sample.java"),
                GradleProjectFactory.SAMPLE.replace("return true;", "return false;"));
        TestRun red = executor.runTests(projectRoot, 0);

        assertEquals(0, green.exitCode(), green.output());
        assertNotEquals(0, red.exitCode());
    }

    @Test
    void defaultTestCommandExcludesNoMutateTaggedTests() throws Exception {
        Path projectRoot = GradleProjectFactory.singleProject("gradle-no-mutate");
        Files.writeString(projectRoot.resolve("src/test/java/demo/SlowTest.java"), """
                package demo;

                import org.junit.jupiter.api.Tag;
                import org.junit.jupiter.api.Test;

                import static org.junit.jupiter.api.Assertions.fail;

                @Tag("no-mutate")
                class SlowTest {
                    @Test
                    void excludedFromMutationRuns() {
                        fail("no-mutate tests must not run");
                    }
                }
                """);

        TestRun run = new ProcessTestCommandExecutor().runTests(projectRoot, 0);

        assertEquals(0, run.exitCode(), run.output());
    }

    @Test
    void timesOutLongRunningGradleTests() throws Exception {
        Path projectRoot = GradleProjectFactory.singleProject("gradle-timeout");
        Files.writeString(projectRoot.resolve("src/test/java/demo/SampleTest.java"), """
                package demo;

                import org.junit.jupiter.api.Test;

                class SampleTest {
                    @Test
                    void waitsTooLong() throws Exception {
                        Thread.sleep(60000);
                    }
                }
                """);

        TestRun result = new ProcessTestCommandExecutor().runTests(projectRoot, 50);

        assertEquals(124, result.exitCode());
        assertTrue(result.timedOut());
    }

    @Test
    void subprojectWorkerCopyRunsTestsAgainstCopiedBuild() throws Exception {
        Path buildRoot = GradleProjectFactory.multiProject("gradle-multi-worker");
        Path app = buildRoot.resolve("app");

        try (WorkerWorkspaces workspaces = new CopiedWorkspaceManager().createWorkerWorkspaces(app, 1)) {
            Path workerModuleRoot = workspaces.workerRoots().get(0);
            Files.writeString(workerModuleRoot.resolve("src/main/java/demo/Sample.java"),
                    GradleProjectFactory.SAMPLE.replace("return true;", "return false;"));

            TestRun mutant = new ProcessTestCommandExecutor().runTests(workerModuleRoot, 0);
            TestRun original = new ProcessTestCommandExecutor().runTests(app, 0);

            assertNotEquals(0, mutant.exitCode(), mutant.output());
            assertFalse(mutant.output().contains("is not part of the build"), mutant.output());
            assertEquals(0, original.exitCode(), original.output());
        }
    }
}

final class GradleProjectFactory {

    static final String SAMPLE = """
            package demo;

            class Sample {
                boolean truth() {
                    return true;
                }
            }
            """;

    private static final String BUILD = """
            plugins { id 'java' }
            repositories { mavenCentral() }
            dependencies {
                testImplementation 'org.junit.jupiter:junit-jupiter:5.10.2'
                testRuntimeOnly 'org.junit.platform:junit-platform-launcher'
            }
            test { useJUnitPlatform() }
            """;

    private static final String TEST = """
            package demo;

            import org.junit.jupiter.api.Test;

            import static org.junit.jupiter.api.Assertions.assertTrue;

            class SampleTest {
                @Test
                void truthIsTrue() {
                    assertTrue(new Sample().truth());
                }
            }
            """;

    private GradleProjectFactory() {
    }

    static Path singleProject(String name) throws IOException {
        Path root = Files.createTempDirectory(name);
        Files.writeString(root.resolve("settings.gradle"), "rootProject.name = 'demo'\n");
        writeJavaProject(root);
        return root;
    }

    static Path multiProject(String name) throws IOException {
        Path root = Files.createTempDirectory(name);
        Files.writeString(root.resolve("settings.gradle"), "rootProject.name = 'multi'\ninclude 'app', 'core'\n");
        writeJavaProject(root.resolve("app"));
        Files.createDirectories(root.resolve("core"));
        Files.writeString(root.resolve("core/build.gradle"), "plugins { id 'java' }\n");
        return root;
    }

    private static void writeJavaProject(Path root) throws IOException {
        Files.createDirectories(root.resolve("src/main/java/demo"));
        Files.createDirectories(root.resolve("src/test/java/demo"));
        Files.writeString(root.resolve("build.gradle"), BUILD);
        Files.writeString(root.resolve("src/main/java/demo/Sample.java"), SAMPLE);
        Files.writeString(root.resolve("src/test/java/demo/SampleTest.java"), TEST);
    }
}
