/*
 * Copyright and related rights waived via CC0
 *
 * You should have received a copy of the CC0 legalcode along with this
 * work. If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */
package org.graalvm.internal.tck;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.graalvm.internal.tck.model.grype.GrypeEntry;
import org.gradle.api.DefaultTask;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.options.Option;
import org.gradle.process.ExecOperations;
import org.gradle.process.ExecResult;

import javax.inject.Inject;
import java.io.*;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Implements §AR-test-harness.6 — the {@code checkAllowedDockerImages} task that scans allowed
 * images for vulnerabilities with grype (§AR-scan-docker-images).
 */
@SuppressWarnings("unused")
public abstract class GrypeTask extends DefaultTask {

    @Inject
    protected abstract ExecOperations getExecOperations();

    @Option(option = "baseCommit", description = "Last commit from master")
    void setBaseCommit(String baseCommit) {
        this.baseCommit = baseCommit;
    }

    @Option(option = "newCommit", description = "HEAD commit of the pull request")
    void setNewCommit(String newCommit) {
        this.newCommit = newCommit;
    }

    private String newCommit;
    private String baseCommit;

    private static final String JQ_MATCHER = ".matches | .[] | .vulnerability | select(.severity | (contains(\"High\") or contains(\"Critical\")))";
    private static final String DOCKERFILE_DIRECTORY = "allowed-docker-images";
    private static final String DOCKERFILE_PATH = "tests/tck-build-logic/src/main/resources/" + DOCKERFILE_DIRECTORY;
    private static final String FROM_DIRECTIVE = "FROM";

    private static final String HIGH_VULNERABILITY = "HIGH";
    private static final String CRITICAL_VULNERABILITY = "CRITICAL";

    private record Vulnerabilities(int critical, int high){}

    private record DockerImage(String image, Vulnerabilities vulnerabilities) {
        public String getImageName() {
            return DockerUtils.getImageName(image);
        }

        public boolean isVulnerableImage() {
            return vulnerabilities.critical() > 0 || vulnerabilities.high() > 0;
        }

        public boolean isNotMoreVulnerable(DockerImage other) {
            return this.vulnerabilities.critical() <= other.vulnerabilities().critical() && this.vulnerabilities.high() <= other.vulnerabilities().high();
        }

        public void printVulnerabilityStatus() {
            System.out.println("Image: " + image + " contains " + vulnerabilities.critical() + " critical and " + vulnerabilities.high() + " high vulnerabilities");
        }
    }

    @TaskAction
    void run() throws IllegalStateException, IOException, URISyntaxException {
        boolean scanAllAllowedImages = baseCommit == null && newCommit == null;
        if (scanAllAllowedImages) {
            scanAllImages();
        } else {
            scanChangedImages();
        }
    }

    /**
     * Re-scans all images from allowed images list
     */
    private void scanAllImages() {
        Set<DockerImage> imagesToCheck = DockerUtils.getAllAllowedImages().stream().map(this::makeDockerImage).collect(Collectors.toSet());
        List<DockerImage> vulnerableImages = imagesToCheck.stream().filter(DockerImage::isVulnerableImage).toList();

        if (!vulnerableImages.isEmpty()) {
            vulnerableImages.forEach(DockerImage::printVulnerabilityStatus);
            throw new IllegalStateException("Highly vulnerable images found. Please check the list of vulnerable images provided above.");
        }
    }

    /**
     * Scans images that have been changed between org.graalvm.internal.tck.GrypeTask#baseCommit and org.graalvm.internal.tck.GrypeTask#newCommit.
     * An image that is already allowed at the base commit must not be more vulnerable than its base-commit version;
     * an image that is not allowed yet has nothing to compare against, so it establishes its own baseline
     * (§AR-scan-docker-images).
     */
    private void scanChangedImages() throws IOException, URISyntaxException {
        Set<DockerImage> imagesToCheck = getChangedImages().stream().map(this::makeDockerImage).collect(Collectors.toSet());
        List<DockerImage> vulnerableImages = imagesToCheck.stream().filter(DockerImage::isVulnerableImage).toList();
        if (vulnerableImages.isEmpty()) {
            return;
        }

        Set<String> currentlyAllowedImages = getAllowedImagesFromBaseCommit();
        int acceptedImages = 0;

        for (DockerImage image : vulnerableImages) {
            image.printVulnerabilityStatus();

            // get allowed image with the same name, if it exists
            Optional<String> existingAllowedImage = currentlyAllowedImages.stream()
                    .filter(allowedImage -> DockerUtils.getImageName(allowedImage).equalsIgnoreCase(image.getImageName()))
                    .findFirst();

            if (existingAllowedImage.isEmpty()) {
                // the image is allowed for the first time: its counts printed above become the baseline
                System.out.println("Accepting: " + image.image() + " because it is not allowed yet. "
                        + "The vulnerabilities reported above become the baseline that later changes to this image must not exceed");
                acceptedImages++;
                continue;
            }

            // check if a new image is not more vulnerable than the existing one
            DockerImage imageToCompare = makeDockerImage(existingAllowedImage.get());
            imageToCompare.printVulnerabilityStatus();

            if (image.isNotMoreVulnerable(imageToCompare)) {
                System.out.println("Accepting: " + image.image() + " because it does not have more vulnerabilities than existing: " + imageToCompare.image());
                acceptedImages++;
            }
        }

        if (acceptedImages < vulnerableImages.size()) {
            throw new IllegalStateException("Highly vulnerable images found. Please check the list of vulnerable images provided above.");
        }
    }

    private DockerImage makeDockerImage(String image) {
        System.out.println("Generating info for docker image: " + image);
        try {
            return new DockerImage(image, getVulnerabilities(image));
        } catch (IOException e) {
            throw new RuntimeException("Cannot parse grype output for image: " + image + " .Reason: " + e.getMessage());
        }
    }

    private Vulnerabilities getVulnerabilities(String image) throws IOException {
        int numberOfHigh = 0;
        int numberOfCritical = 0;
        // Run the commands separately: a shell pipeline returns only the status of jq,
        // which can hide a failed Grype scan (§AR-scan-docker-images).
        ByteArrayOutputStream grypeOutput = new ByteArrayOutputStream();
        getExecOperations().exec(execSpec -> {
            execSpec.commandLine("grype", "-o", "json", image);
            execSpec.setStandardOutput(grypeOutput);
        }).assertNormalExitValue();

        ByteArrayOutputStream execOutput = new ByteArrayOutputStream();
        try (ByteArrayInputStream grypeInput = new ByteArrayInputStream(grypeOutput.toByteArray())) {
            getExecOperations().exec(execSpec -> {
                execSpec.commandLine("jq", "-c", JQ_MATCHER);
                execSpec.setStandardInput(grypeInput);
                execSpec.setStandardOutput(execOutput);
            }).assertNormalExitValue();
        }

        // parse Grype output
        ByteArrayInputStream inputStream = new ByteArrayInputStream(execOutput.toByteArray());
        ObjectMapper mapper = new ObjectMapper();
        JsonFactory factory = mapper.getFactory();
        try (JsonParser parser = factory.createParser(inputStream)) {
            while (!parser.isClosed()) {
                if (parser.nextToken() == null) {
                    break;
                }

                if (parser.currentToken() != com.fasterxml.jackson.core.JsonToken.START_OBJECT) {
                    continue;
                }

                GrypeEntry vuln = mapper.readValue(parser, GrypeEntry.class);
                if (vuln.severity.equalsIgnoreCase(CRITICAL_VULNERABILITY)) {
                    numberOfCritical++;
                }

                if (vuln.severity.equalsIgnoreCase(HIGH_VULNERABILITY)) {
                    numberOfHigh++;
                }
            }
        }

        return new Vulnerabilities(numberOfCritical, numberOfHigh);
    }

    /**
     * Get all docker images introduced between two commits
     */
    private Set<String> getChangedImages() throws IOException, URISyntaxException {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        getExecOperations().exec(spec -> {
            spec.setStandardOutput(outputStream);
            spec.commandLine("git", "diff", "--name-only", "--diff-filter=ACMRT", baseCommit, newCommit);
        });

        String output = outputStream.toString(StandardCharsets.UTF_8);
        List<URL> diffFiles = Arrays.stream(output.split("\\r?\\n"))
                .filter(path -> path.contains(DOCKERFILE_DIRECTORY))
                .map(path -> path.substring(path.lastIndexOf("/") + 1))
                .map(DockerUtils::getDockerFile)
                .toList();

        if (diffFiles.isEmpty()) {
            throw new RuntimeException("There are no changed or new docker image founded. " +
                    "This task should be executed only if there are changes in allowed-docker-images directory.");
        }

        return DockerUtils.extractImagesNames(diffFiles);
    }

    /**
     * Returns all docker images that are allowed at org.graalvm.internal.tck.GrypeTask#baseCommit, which is the
     * baseline a changed image is compared against (§AR-scan-docker-images). Reading the base commit rather than a
     * fixed branch keeps a pull request measured against the commit it branched from.
     */
    private Set<String> getAllowedImagesFromBaseCommit() {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        ExecResult result = getExecOperations().exec(spec -> {
            spec.setStandardOutput(outputStream);
            spec.setIgnoreExitValue(true);
            spec.commandLine("git", "grep", "-h", "^" + FROM_DIRECTIVE + " ", baseCommit, "--", DOCKERFILE_PATH);
        });

        // git grep exits with 1 when nothing matches, which is the legitimate "no image is allowed yet" case
        if (result.getExitValue() > 1) {
            result.assertNormalExitValue();
        }

        return Arrays.stream(outputStream.toString(StandardCharsets.UTF_8).split("\\r?\\n"))
                .map(String::trim)
                .filter(line -> line.startsWith(FROM_DIRECTIVE))
                .map(line -> line.substring(FROM_DIRECTIVE.length()).trim())
                .collect(Collectors.toSet());
    }
}
