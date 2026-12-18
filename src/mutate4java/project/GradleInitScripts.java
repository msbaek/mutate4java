package mutate4java.project;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Materializes Gradle init scripts as temporary files, because Gradle only accepts them by path.
 */
public final class GradleInitScripts {

    private static Path testScript;

    private GradleInitScripts() {
    }

    /**
     * Shared by all worker processes of this JVM; deleted on JVM exit.
     */
    public static synchronized Path testScript() throws IOException {
        if (testScript == null || !Files.exists(testScript)) {
            testScript = write("mutate4java-test", BuildTool.GRADLE_TEST_INIT_SCRIPT);
            testScript.toFile().deleteOnExit();
        }
        return testScript;
    }

    public static Path write(String prefix, String content) throws IOException {
        Path script = Files.createTempFile(prefix, ".gradle");
        Files.writeString(script, content);
        return script;
    }
}
