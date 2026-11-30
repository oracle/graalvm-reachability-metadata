# Copyright and related rights waived via CC0
#
# You should have received a copy of the CC0 legalcode along with this
# work. If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.

"""Tests for routes from recorded calling contexts: parsing the section,
ranking its stacks by test source and library membership, and rendering the
chosen stack.

§AR-code-coverage-deep-navigation.2
"""

import os
import shutil
import tempfile
import unittest

from utility_scripts import code_coverage_profile_report as report_module
from utility_scripts.code_coverage_model import MethodRef
from utility_scripts.code_coverage_profile_graph import CallGraph, load_call_graph
from utility_scripts.code_coverage_profile_records import NearCallRecord
from utility_scripts.code_coverage_profile_render import write_markdown
from utility_scripts.code_coverage_profile_routes import (
    Sample,
    SampledProfile,
    load_sampled_profile,
    sampled_profile_from_document,
)
from utility_scripts.code_coverage_profile_trace import FrameClassifier, SampleTrace, TestProject

from tests.code_coverage_profile_support import (
    FIXTURES,
    INIT_ID,
    PARSE_ID,
    RELOAD_ID,
    RESOLVE_ID,
    _load_inventory,
    _load_jacoco,
)

#: A coverage test whose name has no `Test` suffix; its source makes it a test.
CHECKS = MethodRef("com.example.RegistryChecks", "covers", (), "void")
#: A library type named like a test; no suite holds its source.
SELF_TEST = MethodRef("com.example.SelfTest", "run", (), "void")
#: A dependency frame between the test and the library.
HELPER = MethodRef("org.other.Helper", "run", (), "void")


class RecordedContextParsingTest(unittest.TestCase):

    def test_calling_contexts_parse_beside_samples_root_first(self) -> None:
        refs: dict[int, MethodRef] = {1: CHECKS, 2: SELF_TEST, 3: HELPER}
        graph = CallGraph(
            methods={10: SELF_TEST, 11: HELPER},
            key_to_id={SELF_TEST.canonical_id: 10, HELPER.canonical_id: 11},
        )
        document: dict = {
            "samplingProfiles": [{"ctx": "2:0<1:4", "records": [5]}],
            # Leaf-first like samples; a zero count is a stack that never ran.
            "callingContexts": [
                {"ctx": "3:0<2:7<1:4", "records": [2, 1]},
                {"ctx": "2:0<1:4", "records": [0]},
            ],
        }
        profile: SampledProfile = sampled_profile_from_document(document, graph, refs, "fixture.iprof")

        self.assertEqual(profile.recorded_context_count, 1)
        context: Sample = profile.contexts[0]
        self.assertEqual(context.context_id, "context-1")
        self.assertEqual(context.count, 3)
        self.assertEqual([ref for ref, _ in context.full_path], [CHECKS, SELF_TEST, HELPER])
        self.assertEqual(context.path, [(10, 7), (11, 0)])
        # Recorded contexts never count as samples.
        self.assertEqual(profile.total_sample_count, 5)
        self.assertEqual([sample.context_id for sample in profile.samples], ["sample-1"])


class RecordedRouteTest(unittest.TestCase):

    def setUp(self) -> None:
        self.work: str = tempfile.mkdtemp(prefix="recorded-routes-")
        self.addCleanup(shutil.rmtree, self.work, True)
        source: str = os.path.join(self.work, "src/test/java/com/example/RegistryChecks.java")
        os.makedirs(os.path.dirname(source))
        with open(source, "w", encoding="utf-8") as test_source:
            test_source.write("package com.example;\nclass RegistryChecks {}\n")
        self.project = TestProject(self.work)
        self.graph: CallGraph = load_call_graph(FIXTURES)
        self.profile: SampledProfile = load_sampled_profile(
            os.path.join(FIXTURES, "near_call_sampling.iprof"), self.graph
        )
        self.init: int = self.graph.key_to_id[INIT_ID]
        self.reload: int = self.graph.key_to_id[RELOAD_ID]

    def _context(self, context_id: str, frames: list[MethodRef | int], count: int) -> Sample:
        """A recorded stack, root-first; an int names a graph method."""
        full_path: list[tuple[MethodRef, int]] = [
            (self.graph.methods[frame] if isinstance(frame, int) else frame, 3) for frame in frames
        ]
        indexes: list[int] = [index for index, frame in enumerate(frames) if isinstance(frame, int)]
        return Sample(
            context_id=context_id, raw_context="",
            path=[(frames[index], 3) for index in indexes], full_path=full_path,
            path_full_indexes=indexes, count=count,
        )

    def _run(self, owners: set[str] | None = None) -> tuple[dict, list[NearCallRecord]]:
        return report_module.correlate(
            self.profile, self.graph, _load_inventory(), _load_jacoco(),
            frames=FrameClassifier(self.project, owners),
        )

    def _resolve(self, report: dict) -> dict:
        return next(entry for entry in report["uncoveredPaths"] if entry["id"] == RESOLVE_ID)

    def test_a_source_backed_test_without_a_test_suffix_wins_the_tie(self) -> None:
        """Equal distances: the stack whose test frame has a suite source wins
        over the untested one, whatever the test class is called."""
        self.profile.contexts = [
            self._context("context-long", [CHECKS, self.reload, self.init], 9),
            self._context("context-bare", [self.init], 50),
            self._context("context-short", [CHECKS, self.init], 1),
        ]
        report, records = self._run()
        resolve: dict = self._resolve(report)
        self.assertEqual(resolve["joinKind"], "recorded")
        self.assertEqual(resolve["reachingPath"], [INIT_ID, RESOLVE_ID])
        # test → init → resolve: the distance starts below the test frame.
        self.assertEqual(resolve["stepsRemaining"], 2)
        self.assertEqual(resolve["sampleContextId"], "context-short")
        self.assertEqual(resolve["sampleCount"], 1)
        # With recorded contexts, only recorded routes are prompted.
        self.assertEqual(report["promptTargetIds"], [RESOLVE_ID])
        self.assertEqual(report["summary"]["recordedJoins"], 1)
        self.assertEqual(report["summary"]["sampledJoins"], 0)
        self.assertEqual(report["summary"]["recordedContexts"], 3)
        self.assertFalse(any("no recorded calling contexts" in c for c in report["caveats"]))
        record: NearCallRecord = next(
            record for record in records if record.target_ref.canonical_id == RESOLVE_ID)
        self.assertEqual(record.sampled_join_path_index, 0)
        # A target none of whose callers was recorded keeps its static route.
        parse: dict = next(entry for entry in report["uncoveredPaths"] if entry["id"] == PARSE_ID)
        self.assertEqual(parse["joinKind"], "public-entry")

    def test_a_library_type_named_like_a_test_is_no_test_frame(self) -> None:
        """`SelfTest` has no suite source, so its stack is untested and its
        frame counts toward the distance."""
        self.profile.contexts = [
            self._context("context-self-test", [SELF_TEST, self.init], 50),
            self._context("context-checks", [CHECKS, self.reload, self.init], 1),
        ]
        resolve: dict = self._resolve(self._run()[0])
        self.assertEqual(resolve["sampleContextId"], "context-checks")
        self.assertEqual(resolve["stepsRemaining"], 3)

    def test_a_frame_outside_the_library_adds_no_distance(self) -> None:
        """A dependency frame between the test and the caller is not a library
        frame, so the stack through it is the shorter one."""
        self.profile.contexts = [
            self._context("context-reload", [CHECKS, self.reload, self.init], 50),
            self._context("context-helper", [CHECKS, HELPER, self.init], 1),
        ]
        resolve: dict = self._resolve(self._run({"com.example.Registry"})[0])
        self.assertEqual(resolve["sampleContextId"], "context-helper")
        self.assertEqual(resolve["stepsRemaining"], 2)

    def test_the_prompt_shows_the_chosen_recorded_stack_and_its_runs(self) -> None:
        """The chain is the route's own stack, not the most frequent one, and
        its heading says it was recorded and how often it ran."""
        self.profile.contexts = [
            self._context("context-reload", [CHECKS, self.reload, self.init], 50),
            self._context("context-helper", [CHECKS, HELPER, self.init], 1),
        ]
        report, records = self._run({"com.example.Registry"})
        path: str = os.path.join(self.work, "prompt.md")
        write_markdown(report, records, self.graph, "com.example:demo:1.0.0", 0, path,
                       trace=SampleTrace(self.profile, self.graph, self.project,
                                         {"com.example.Registry"}))
        with open(path, encoding="utf-8") as prompt:
            markdown: str = prompt.read()

        group: str = markdown.split("Observed (recorded, ran once):\n", 1)[1]
        self.assertTrue(group.startswith(
            "`RegistryChecks.covers() → Helper.run() → Registry.init()`\n"
            "Test file: `src/test/java/com/example/RegistryChecks.java`\n\n"
            "Uncovered paths:\n`Registry.init() → resolve(...)`\n"
        ), group)
        self.assertNotIn("Observed (sampled):", markdown)
        self.assertNotIn("reload()", group.split("\n\n", 1)[0])


if __name__ == "__main__":
    unittest.main()
