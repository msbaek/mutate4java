package mutate4java;

import mutate4java.project.BuildTool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuildToolTest {

    @TempDir
    Path tempDir;

    @Test
    void defaultsToMavenWhenNoBuildFileExists() {
        assertEquals(BuildTool.MAVEN, BuildTool.detect(tempDir));
        assertFalse(BuildTool.isModuleRoot(tempDir));
    }

    @Test
    void detectsGradleFromGroovyOrKotlinBuildFiles() throws Exception {
        for (String marker : List.of("build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts")) {
            Path module = Files.createDirectories(tempDir.resolve(marker.replace('.', '_')));
            Files.writeString(module.resolve(marker), "");

            assertEquals(BuildTool.GRADLE, BuildTool.detect(module), marker);
            assertTrue(BuildTool.isModuleRoot(module), marker);
        }
    }

    @Test
    void prefersMavenWhenBothPomAndGradleBuildExist() throws Exception {
        Files.writeString(tempDir.resolve("pom.xml"), "<project/>");
        Files.writeString(tempDir.resolve("build.gradle"), "");

        assertEquals(BuildTool.MAVEN, BuildTool.detect(tempDir));
    }

    @Test
    void jacocoXmlLocationDependsOnBuildTool() {
        assertEquals(tempDir.resolve("target/site/jacoco/jacoco.xml"), BuildTool.MAVEN.jacocoXml(tempDir));
        assertEquals(tempDir.resolve("build/reports/jacoco/test/jacocoTestReport.xml"), BuildTool.GRADLE.jacocoXml(tempDir));
    }

    @Test
    void mavenTestCommandExcludesNoMutateTag() {
        assertEquals(List.of("mvn", "test", "-DexcludeTags=no-mutate"),
                BuildTool.MAVEN.testCommand(tempDir, tempDir.resolve("unused.gradle")));
    }

    @Test
    void gradleTestCommandUsesWrapperOfBuildRootAndInitScript() throws Exception {
        Path module = Files.createDirectories(tempDir.resolve("app"));
        Files.writeString(tempDir.resolve("settings.gradle"), "include 'app'");
        Files.writeString(module.resolve("build.gradle"), "");
        Files.writeString(tempDir.resolve("gradlew"), "#!/bin/sh");
        Path initScript = tempDir.resolve("init.gradle");

        assertEquals(List.of(tempDir.resolve("gradlew").toString(), "--init-script", initScript.toString(), "test"),
                BuildTool.GRADLE.testCommand(module, initScript));
        assertEquals(List.of(tempDir.resolve("gradlew").toString(), "-q", "--init-script", initScript.toString(),
                        "test", "jacocoTestReport"),
                BuildTool.GRADLE.coverageCommand(module, initScript));
    }

    @Test
    void gradleCommandIgnoresWrapperAboveBuildRoot() throws Exception {
        Path module = Files.createDirectories(tempDir.resolve("standalone"));
        Files.writeString(module.resolve("build.gradle"), "");
        Files.writeString(tempDir.resolve("gradlew"), "#!/bin/sh");

        assertEquals("gradle", BuildTool.GRADLE.testCommand(module, tempDir.resolve("init.gradle")).get(0));
    }

    @Test
    void gradleCommandFallsBackToGradleOnPathWithoutWrapper() {
        assertEquals("gradle", BuildTool.GRADLE.testCommand(tempDir, tempDir.resolve("init.gradle")).get(0));
    }

    @Test
    void gradleNoMutateInitScriptExcludesTagOnlyForJUnitPlatform() {
        assertTrue(BuildTool.GRADLE_TEST_INIT_SCRIPT.contains("JUnitPlatformOptions"));
        assertTrue(BuildTool.GRADLE_TEST_INIT_SCRIPT.contains("excludeTags 'no-mutate'"));
        assertTrue(BuildTool.GRADLE_COVERAGE_INIT_SCRIPT.contains("apply plugin: 'jacoco'"));
        assertTrue(BuildTool.GRADLE_COVERAGE_INIT_SCRIPT.contains("xml.required = true"));
    }

    @Test
    void gradleSubprojectCopiesFromNearestSettingsDirectory() throws Exception {
        Files.writeString(tempDir.resolve("settings.gradle"), "include 'app'");
        Path module = Files.createDirectories(tempDir.resolve("app"));
        Files.writeString(module.resolve("build.gradle"), "");

        assertEquals(tempDir, BuildTool.GRADLE.copyRoot(module));
        assertEquals(tempDir, BuildTool.GRADLE.copyRoot(tempDir));
    }

    @Test
    void gradleStandaloneBuildCopiesItself() throws Exception {
        Files.writeString(tempDir.resolve("build.gradle"), "");

        assertEquals(tempDir, BuildTool.GRADLE.copyRoot(tempDir));
    }

    @Test
    void mavenAlwaysCopiesModuleRoot() throws Exception {
        Path module = Files.createDirectories(tempDir.resolve("child"));
        Files.writeString(tempDir.resolve("pom.xml"), "<project/>");
        Files.writeString(module.resolve("pom.xml"), "<project/>");

        assertEquals(module, BuildTool.MAVEN.copyRoot(module));
    }

    @Test
    void buildOutputDirectoriesDependOnBuildTool() throws Exception {
        Path app = Files.createDirectories(tempDir.resolve("app"));
        Files.writeString(app.resolve("build.gradle.kts"), "");
        Path sourcePackageNamedBuild = Files.createDirectories(app.resolve("src/main/java/demo/build"));

        assertTrue(BuildTool.MAVEN.isBuildOutput(tempDir.resolve("target"), tempDir));
        assertFalse(BuildTool.MAVEN.isBuildOutput(app.resolve("target"), tempDir));
        assertTrue(BuildTool.GRADLE.isBuildOutput(app.resolve("build"), tempDir));
        assertTrue(BuildTool.GRADLE.isBuildOutput(tempDir.resolve(".gradle"), tempDir));
        assertFalse(BuildTool.GRADLE.isBuildOutput(sourcePackageNamedBuild, tempDir));
    }
}
