package mutate4java;

import mutate4java.project.*;
import mutate4java.report.*;

import mutate4java.model.*;

import mutate4java.cli.*;
import mutate4java.engine.*;

import mutate4java.selection.*;

import mutate4java.analysis.*;
import mutate4java.coverage.*;
import mutate4java.exec.*;
import mutate4java.manifest.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CopiedWorkspaceManagerTest {

    @TempDir
    Path tempDir;

    @Test
    void createsWorkerCopiesWithoutCopyingExistingTargetOutput() throws Exception {
        Path moduleRoot = tempDir.resolve("demo-module");
        Files.createDirectories(moduleRoot.resolve("src/main/java/demo"));
        Files.createDirectories(moduleRoot.resolve("target/classes"));
        Files.writeString(moduleRoot.resolve("pom.xml"), "<project/>");
        Files.writeString(moduleRoot.resolve("src/main/java/demo/App.java"), "class App {}");
        Files.writeString(moduleRoot.resolve("target/classes/App.class"), "compiled");

        try (WorkerWorkspaces workspaces = new CopiedWorkspaceManager().createWorkerWorkspaces(moduleRoot, 2)) {
            Path workerRoot = workspaces.workerRoots().get(0);
            assertTrue(Files.exists(workerRoot.resolve("pom.xml")));
            assertTrue(Files.exists(workerRoot.resolve("src/main/java/demo/App.java")));
            assertFalse(Files.exists(workerRoot.resolve("target/classes/App.class")));
        }
    }

    @Test
    void gradleWorkersLiveUnderBuildAndSkipGradleOutput() throws Exception {
        Path moduleRoot = tempDir.resolve("gradle-module");
        Files.createDirectories(moduleRoot.resolve("src/main/java/demo/build"));
        Files.createDirectories(moduleRoot.resolve("build/classes"));
        Files.createDirectories(moduleRoot.resolve(".gradle"));
        Files.writeString(moduleRoot.resolve("settings.gradle"), "");
        Files.writeString(moduleRoot.resolve("build.gradle"), "plugins { id 'java' }");
        Files.writeString(moduleRoot.resolve("src/main/java/demo/build/Tool.java"), "class Tool {}");
        Files.writeString(moduleRoot.resolve("build/classes/App.class"), "compiled");
        Files.writeString(moduleRoot.resolve(".gradle/state.bin"), "cache");

        try (WorkerWorkspaces workspaces = new CopiedWorkspaceManager().createWorkerWorkspaces(moduleRoot, 1)) {
            Path workerRoot = workspaces.workerRoots().get(0);
            assertTrue(workerRoot.startsWith(moduleRoot.resolve("build/mutation-workers")));
            assertTrue(Files.exists(workerRoot.resolve("build.gradle")));
            assertTrue(Files.exists(workerRoot.resolve("src/main/java/demo/build/Tool.java")));
            assertFalse(Files.exists(workerRoot.resolve("build/classes/App.class")));
            assertFalse(Files.exists(workerRoot.resolve(".gradle/state.bin")));
        }
    }

    @Test
    void gradleSubprojectWorkersCopyWholeBuildAndPointAtSubproject() throws Exception {
        Path buildRoot = tempDir.resolve("multi");
        Path app = buildRoot.resolve("app");
        Path core = buildRoot.resolve("core");
        Files.createDirectories(app.resolve("src/main/java/demo"));
        Files.createDirectories(core.resolve("build/libs"));
        Files.writeString(buildRoot.resolve("settings.gradle"), "include 'app', 'core'");
        Files.writeString(app.resolve("build.gradle"), "");
        Files.writeString(core.resolve("build.gradle"), "");
        Files.writeString(app.resolve("src/main/java/demo/App.java"), "class App {}");
        Files.writeString(core.resolve("build/libs/core.jar"), "jar");

        try (WorkerWorkspaces workspaces = new CopiedWorkspaceManager().createWorkerWorkspaces(app, 1)) {
            Path workerModuleRoot = workspaces.workerRoots().get(0);
            Path workerBuildRoot = workerModuleRoot.getParent();
            assertTrue(workerModuleRoot.startsWith(app.resolve("build/mutation-workers")));
            assertEquals("app", workerModuleRoot.getFileName().toString());
            assertTrue(Files.exists(workerBuildRoot.resolve("settings.gradle")));
            assertTrue(Files.exists(workerBuildRoot.resolve("core/build.gradle")));
            assertTrue(Files.exists(workerModuleRoot.resolve("src/main/java/demo/App.java")));
            assertFalse(Files.exists(workerBuildRoot.resolve("core/build/libs/core.jar")));
        }
    }

    @Test
    void cleansUpWorkerRunDirectoryOnClose() throws Exception {
        Path moduleRoot = tempDir.resolve("demo-module");
        Files.createDirectories(moduleRoot.resolve("src/main/java/demo"));
        Files.writeString(moduleRoot.resolve("pom.xml"), "<project/>");
        Files.writeString(moduleRoot.resolve("src/main/java/demo/App.java"), "class App {}");

        WorkerWorkspaces workspaces = new CopiedWorkspaceManager().createWorkerWorkspaces(moduleRoot, 1);
        Path runRoot = workspaces.runRoot();
        Path nestedTargetFile = runRoot.resolve("worker-1/target/surefire-reports/result.txt");
        Files.createDirectories(nestedTargetFile.getParent());
        Files.writeString(nestedTargetFile, "done");

        assertTrue(Files.exists(runRoot));
        workspaces.close();

        assertFalse(Files.exists(runRoot));
    }
}
