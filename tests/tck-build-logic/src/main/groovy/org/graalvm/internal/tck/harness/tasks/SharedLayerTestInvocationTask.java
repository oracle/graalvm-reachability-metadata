/*
 * Copyright and related rights waived via CC0
 *
 * You should have received a copy of the CC0 legalcode along with this
 * work. If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */
package org.graalvm.internal.tck.harness.tasks;

import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.graalvm.internal.tck.utils.BaseLayerUtils;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Task that runs native tests with the shared Native Image base layer.
 * <p>
 * Implements §AR-test-harness.3 — the LayerUse test lane.
 */
@SuppressWarnings("unused")
public abstract class SharedLayerTestInvocationTask extends TestInvocationTask {
    private static final String CONTINUE_ON_COORDINATE_FAILURE_PROPERTY = "tck.layered.continueOnCoordinateFailure";
    private static final String COORDINATE_FAILURE_REPORT_PROPERTY = "tck.layered.coordinateFailureReport";

    /// Select and shard each suite independently (§FS-tests.3.8).
    @Input
    public abstract Property<Boolean> getRealUseSuite();

    public SharedLayerTestInvocationTask() {
        getRealUseSuite().convention(false);
    }

    @Override
    protected List<String> computeMatchingCoordinates(String filter) {
        return getRealUseSuite().get()
                ? tckExtension.getMatchingRealUseCoordinates(filter)
                : super.computeMatchingCoordinates(filter);
    }

    @Override
    protected List<Path> workingDirsFor(String coordinates) {
        return getRealUseSuite().get()
                ? List.of(tckExtension.getRealUseTestDir(coordinates).orElseThrow())
                : super.workingDirsFor(coordinates);
    }

    @Override
    protected boolean failWhenFilterSelectsNothing() {
        return !getRealUseSuite().get();
    }

    @Override
    public List<String> commandFor(String coordinates) {
        List<String> command = super.commandFor(coordinates);
        if (!getRealUseSuite().get() && !getProject().hasProperty("includeCodeCoverageSuite")) {
            command.add("-PincludeCodeCoverageSuite=true");
        }
        command.add("-Ptck.baseLayerFile=" + baseLayerFileFor(coordinates).getAbsolutePath());
        return command;
    }

    protected File baseLayerFileFor(String coordinates) {
        return BaseLayerUtils.resolveBaseLayerFile(getProject());
    }

    @Override
    protected String errorMessageFor(String coordinates, int exitCode) {
        return "Shared layer test for " + coordinates + " failed with exit code " + exitCode + ".";
    }

    @Override
    protected boolean continueOnCoordinateFailure() {
        Object continueOnFailure = getProject().findProperty(CONTINUE_ON_COORDINATE_FAILURE_PROPERTY);
        return Boolean.parseBoolean(Objects.toString(continueOnFailure, "false"));
    }

    @Override
    protected File coordinateFailureReportFile() {
        Object reportPath = getProject().findProperty(COORDINATE_FAILURE_REPORT_PROPERTY);
        if (reportPath == null) {
            return null;
        }
        return getProject().file(reportPath.toString());
    }
}
