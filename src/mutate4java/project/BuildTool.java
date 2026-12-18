package mutate4java.project;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Build tool of the target module: decides coverage and test commands, report locations,
 * and which part of the build a worker copy needs.
 */
public enum BuildTool {

    MAVEN("target") {
        @Override
        public Path jacocoXml(Path moduleRoot) {
            return moduleRoot.resolve("target/site/jacoco/jacoco.xml");
        }

        @Override
        public List<Path> staleCoverage(Path moduleRoot) {
            return List.of(moduleRoot.resolve("target/site/jacoco"), moduleRoot.resolve("target/jacoco.exec"));
        }

        @Override
        public List<String> coverageCommand(Path moduleRoot, Path initScript) {
            return List.of(
                    "mvn", "-q",
                    "org.jacoco:jacoco-maven-plugin:0.8.12:prepare-agent",
                    "test",
                    "org.jacoco:jacoco-maven-plugin:0.8.12:report"
            );
        }

        @Override
        public List<String> testCommand(Path moduleRoot, Path initScript) {
            return List.of("mvn", "test", "-DexcludeTags=no-mutate");
        }

        @Override
        public Path copyRoot(Path moduleRoot) {
            return moduleRoot;
        }

        @Override
        public boolean isBuildOutput(Path dir, Path copyRoot) {
            return dir.normalize().equals(copyRoot.resolve("target").normalize());
        }
    },

    GRADLE("build") {
        @Override
        public Path jacocoXml(Path moduleRoot) {
            return moduleRoot.resolve("build/reports/jacoco/test/jacocoTestReport.xml");
        }

        @Override
        public List<Path> staleCoverage(Path moduleRoot) {
            return List.of(moduleRoot.resolve("build/reports/jacoco"), moduleRoot.resolve("build/jacoco"));
        }

        @Override
        public List<String> coverageCommand(Path moduleRoot, Path initScript) {
            return List.of(gradleExecutable(moduleRoot), "-q", "--init-script", initScript.toString(),
                    "test", "jacocoTestReport");
        }

        @Override
        public List<String> testCommand(Path moduleRoot, Path initScript) {
            return List.of(gradleExecutable(moduleRoot), "--init-script", initScript.toString(), "test");
        }

        /**
         * A subproject cannot build outside its settings file, so workers copy the whole build.
         */
        @Override
        public Path copyRoot(Path moduleRoot) {
            for (Path current = moduleRoot; current != null; current = current.getParent()) {
                if (Files.exists(current.resolve("settings.gradle")) || Files.exists(current.resolve("settings.gradle.kts"))) {
                    return current;
                }
            }
            return moduleRoot;
        }

        @Override
        public boolean isBuildOutput(Path dir, Path copyRoot) {
            Path name = dir.getFileName();
            if (name == null) {
                return false;
            }
            if (name.toString().equals(".gradle")) {
                return true;
            }
            return name.toString().equals("build") && dir.getParent() != null && hasGradleMarker(dir.getParent());
        }
    };

    /**
     * Applies JaCoCo to every Java project without touching the target build files.
     */
    public static final String GRADLE_COVERAGE_INIT_SCRIPT = """
            allprojects {
                plugins.withId('java') {
                    apply plugin: 'jacoco'
                    tasks.named('jacocoTestReport') {
                        reports {
                            xml.required = true
                        }
                    }
                }
            }
            """;

    /**
     * Gradle has no CLI switch for JUnit tag filters; configure them after build scripts chose the framework.
     */
    public static final String GRADLE_TEST_INIT_SCRIPT = """
            gradle.projectsEvaluated {
                allprojects {
                    tasks.withType(Test).configureEach {
                        if (options instanceof org.gradle.api.tasks.testing.junitplatform.JUnitPlatformOptions) {
                            options.excludeTags 'no-mutate'
                        }
                    }
                }
            }
            """;

    private static final List<String> GRADLE_MARKERS =
            List.of("build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts");

    private final String outputDirectory;

    BuildTool(String outputDirectory) {
        this.outputDirectory = outputDirectory;
    }

    public Path outputDirectory(Path moduleRoot) {
        return moduleRoot.resolve(outputDirectory);
    }

    public abstract Path jacocoXml(Path moduleRoot);

    public abstract List<Path> staleCoverage(Path moduleRoot);

    public abstract List<String> coverageCommand(Path moduleRoot, Path initScript);

    public abstract List<String> testCommand(Path moduleRoot, Path initScript);

    public abstract Path copyRoot(Path moduleRoot);

    public abstract boolean isBuildOutput(Path dir, Path copyRoot);

    public static boolean isModuleRoot(Path dir) {
        return Files.exists(dir.resolve("pom.xml")) || hasGradleMarker(dir);
    }

    public static BuildTool detect(Path moduleRoot) {
        if (!Files.exists(moduleRoot.resolve("pom.xml")) && hasGradleMarker(moduleRoot)) {
            return GRADLE;
        }
        return MAVEN;
    }

    private static boolean hasGradleMarker(Path dir) {
        return GRADLE_MARKERS.stream().anyMatch(marker -> Files.exists(dir.resolve(marker)));
    }

    /**
     * Searches the wrapper only inside the build (module root up to its build root),
     * so a gradlew planted in an unrelated ancestor directory is never executed.
     */
    private static String gradleExecutable(Path moduleRoot) {
        Path buildRoot = GRADLE.copyRoot(moduleRoot).toAbsolutePath();
        for (Path current = moduleRoot.toAbsolutePath(); current != null && current.startsWith(buildRoot);
             current = current.getParent()) {
            Path wrapper = current.resolve("gradlew");
            if (Files.isRegularFile(wrapper)) {
                return wrapper.toString();
            }
        }
        return "gradle";
    }
}
