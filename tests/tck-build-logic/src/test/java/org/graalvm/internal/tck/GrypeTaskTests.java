/*
 * Copyright and related rights waived via CC0
 *
 * You should have received a copy of the CC0 legalcode along with this
 * work. If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */
package org.graalvm.internal.tck;

import org.gradle.api.Action;
import org.gradle.api.DefaultTask;
import org.gradle.api.Project;
import org.gradle.process.ExecOperations;
import org.gradle.process.ExecResult;
import org.gradle.process.ExecSpec;
import org.gradle.process.JavaExecSpec;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import javax.inject.Inject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/// §AR-scan-docker-images: a failed scanner must not be treated as an image without vulnerabilities.
@EnabledOnOs({OS.LINUX, OS.MAC})
class GrypeTaskTests {
    private static final String IMAGE = "nginx:1-alpine-slim";
    private static final String BASE_IMAGE = "nginx:previous";
    private static final String EMPTY = "{\"matches\":[]}";
    private static final String HIGH = report("High");
    private static final String CRITICAL = report("Critical");

    @TempDir
    Path tempDir;

    private Path repo;
    private Path bin;
    private Path baseOutput;
    private Path newOutput;
    private TestGrypeTask task;

    @BeforeEach
    void setUp() throws IOException, InterruptedException {
        repo = Files.createDirectories(tempDir.resolve("repo"));
        bin = Files.createDirectories(tempDir.resolve("bin"));
        baseOutput = tempDir.resolve("base.json");
        newOutput = tempDir.resolve("new.json");
        Files.writeString(baseOutput, HIGH);
        Files.writeString(newOutput, EMPTY);
        writeExecutable(bin.resolve("grype"), """
                #!/bin/sh
                for image; do :; done
                if [ "$image" = "%s" ]; then
                    cat '%s'
                    exit "$(cat '%s')"
                fi
                cat '%s'
                exit "$(cat '%s')"
                """.formatted(BASE_IMAGE, baseOutput, tempDir.resolve("base.exit"), newOutput, tempDir.resolve("new.exit")));
        exitCodes(0, 0);

        git("init", "-q");
        git("config", "user.name", "TCK Test");
        git("config", "user.email", "tck-test@example.com");
        git("config", "commit.gpgsign", "false");

        Project project = ProjectBuilder.builder().withProjectDir(tempDir.toFile()).build();
        ExecServices services = project.getTasks().create("execServices", ExecServices.class);
        ExecOperations real = services.getExecOperations();
        task = project.getTasks().create("checkAllowedDockerImages", TestGrypeTask.class);
        task.delegate = real;
        task.bin = bin;
        task.repo = repo;
    }

    @Test
    void failedScannerFailsForNewImage() throws Exception {
        prepare(false);
        exitCodes(0, 2);
        assertThatThrownBy(() -> task.run()).isInstanceOf(RuntimeException.class)
                .hasMessageContaining("exit value 2");
    }

    @Test
    void failedScannerWithoutOutputFails() throws Exception {
        prepare(false);
        Files.writeString(newOutput, "");
        exitCodes(0, 2);
        assertThatThrownBy(() -> task.run()).isInstanceOf(RuntimeException.class)
                .hasMessageContaining("exit value 2");
    }

    @Test
    void failedBaselineScannerFails() throws Exception {
        prepare(true);
        Files.writeString(newOutput, HIGH);
        Files.writeString(baseOutput, "");
        exitCodes(2, 0);
        assertThatThrownBy(() -> task.run()).isInstanceOf(RuntimeException.class)
                .hasMessageContaining("exit value 2");
    }

    @Test
    void failedFilterFails() throws Exception {
        prepare(false);
        writeExecutable(bin.resolve("jq"), """
                #!/bin/sh
                exit 3
                """);
        assertThatThrownBy(() -> task.run()).isInstanceOf(RuntimeException.class)
                .hasMessageContaining("exit value 3");
    }

    @Test
    void successfulCleanScanPasses() throws Exception {
        prepare(false);
        assertThatCode(() -> task.run()).doesNotThrowAnyException();
    }

    @Test
    void successfulScanReportsHighAndCriticalVulnerabilities() throws Exception {
        prepare(false);
        Files.writeString(newOutput, """
                {"matches":[
                  {"vulnerability":{"severity":"Low"}},
                  {"vulnerability":{"severity":"High"}},
                  {"vulnerability":{"severity":"High"}},
                  {"vulnerability":{"severity":"Critical"}}
                ]}
                """);
        PrintStream original = System.out;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        try (PrintStream stream = new PrintStream(captured, true, StandardCharsets.UTF_8)) {
            System.setOut(stream);
            task.run();
        } finally {
            System.setOut(original);
        }
        assertThat(captured.toString(StandardCharsets.UTF_8))
                .contains("Image: " + IMAGE + " contains 1 critical and 2 high vulnerabilities");
    }

    @Test
    void existingImageWithNoAdditionalVulnerabilitiesPasses() throws Exception {
        prepare(true);
        Files.writeString(newOutput, HIGH);
        assertThatCode(() -> task.run()).doesNotThrowAnyException();
    }

    @Test
    void existingImageWithAdditionalVulnerabilitiesFails() throws Exception {
        prepare(true);
        Files.writeString(newOutput, CRITICAL);
        assertThatThrownBy(() -> task.run()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Highly vulnerable images found");
    }

    private void prepare(boolean existing) throws IOException, InterruptedException {
        Path dockerFile = repo.resolve("tests/tck-build-logic/src/main/resources/allowed-docker-images/Dockerfile-nginx");
        Files.createDirectories(dockerFile.getParent());
        if (existing) {
            Files.writeString(dockerFile, "FROM " + BASE_IMAGE + "\n");
        } else {
            Files.writeString(repo.resolve("README"), "base\n");
        }
        task.setBaseCommit(commit("base"));
        Files.writeString(dockerFile, "FROM " + IMAGE + "\n");
        task.setNewCommit(commit("new"));
    }

    private void exitCodes(int base, int current) throws IOException {
        Files.writeString(tempDir.resolve("base.exit"), Integer.toString(base));
        Files.writeString(tempDir.resolve("new.exit"), Integer.toString(current));
    }

    private static String report(String severity) {
        return "{\"matches\":[{\"vulnerability\":{\"severity\":\"" + severity + "\"}}]}";
    }

    private String commit(String message) throws IOException, InterruptedException {
        git("add", "-A");
        git("-c", "core.hooksPath=/dev/null", "commit", "-q", "-m", message);
        return git("rev-parse", "HEAD").trim();
    }

    private String git(String... arguments) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("git");
        command.addAll(List.of(arguments));
        Process process = new ProcessBuilder(command).directory(repo.toFile()).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int code = process.waitFor();
        if (code != 0) {
            throw new AssertionError("Git command failed: " + command + "\n" + output);
        }
        return output;
    }

    private static void writeExecutable(Path path, String content) throws IOException {
        Files.writeString(path, content);
        assertThat(path.toFile().setExecutable(true)).isTrue();
    }

    public abstract static class ExecServices extends DefaultTask {
        @Inject
        public abstract ExecOperations getExecOperations();
    }

    public abstract static class TestGrypeTask extends GrypeTask {
        ExecOperations delegate;
        Path bin;
        Path repo;

        @Override
        protected ExecOperations getExecOperations() {
            return new ExecOperations() {
                @Override
                public ExecResult exec(Action<? super ExecSpec> action) {
                    return delegate.exec(spec -> {
                        action.execute(spec);
                        spec.setWorkingDir(repo.toFile());
                        spec.environment("PATH", bin + File.pathSeparator + System.getenv("PATH"));
                        if ("grype".equals(spec.getExecutable())) {
                            spec.setExecutable(bin.resolve("grype").toString());
                        } else if ("jq".equals(spec.getExecutable()) && Files.exists(bin.resolve("jq"))) {
                            spec.setExecutable(bin.resolve("jq").toString());
                        }
                    });
                }

                @Override
                public ExecResult javaexec(Action<? super JavaExecSpec> action) {
                    return delegate.javaexec(action);
                }
            };
        }
    }
}
