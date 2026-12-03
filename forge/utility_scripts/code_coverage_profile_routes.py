# Copyright and related rights waived via CC0
#
# You should have received a copy of the CC0 legalcode along with this
# work. If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.

"""Sampled-profile parsing and route computation for the deep-method report.

Maps sampled `.iprof` stacks onto static call-graph ids and computes
deterministic shortest semantic routes from sampled frames and public entries
(§AR-code-coverage-deep-navigation.2).
"""

from __future__ import annotations

import heapq
from dataclasses import dataclass, field
from typing import Protocol

from utility_scripts.code_coverage_jacoco import JacocoMethodCoverage
from utility_scripts.code_coverage_model import MethodRef
from utility_scripts.code_coverage_profile_graph import (
    CallGraph,
    format_static_id,
    resolve_graph_id,
    translated_ref,
)
from utility_scripts.code_coverage_profile_inputs import (
    ProfileFormatError,
    load_json_object,
    profile_tables,
)

# Stack frames owned by these packages are runtime/harness plumbing, never a
# useful join point to show an agent.
FRAMEWORK_TYPE_PREFIXES = (
    "com.oracle.svm.",
    "java.",
    "javax.",
    "jdk.",
    "junit.",
    "org.gradle.",
    "org.graalvm.junit.",
    "org.junit.",
    "sun.",
    "worker.org.gradle.",
)

TEST_TYPE_SUFFIXES = ("IT", "ITCase", "Test", "TestCase", "Tests")


class FrameKinds(Protocol):
    """Which stack frames are tests and which belong to the library: by test
    source and library membership, never by class name
    (§AR-code-coverage-deep-navigation.2)."""

    def is_test(self, ref: MethodRef) -> bool: ...

    def is_library(self, ref: MethodRef) -> bool: ...


@dataclass
class Sample:
    """One sampled context, root-first, with its static-graph projection."""

    context_id: str
    raw_context: str
    path: list[tuple[int, int]]
    full_path: list[tuple[MethodRef, int]]
    path_full_indexes: list[int]
    count: int


@dataclass
class SampledProfile:
    samples: list[Sample] = field(default_factory=list)
    sample_counts: dict[int, int] = field(default_factory=dict)
    total_sample_count: int = 0
    context_count: int = 0
    #: Recorded calling contexts: every stack that entered a library method,
    #: with its exact count (§AR-code-coverage-deep-navigation.1).
    contexts: list[Sample] = field(default_factory=list)

    @property
    def recorded_context_count(self) -> int:
        return len(self.contexts)


@dataclass
class RecordedRoute:
    """A recorded stack whose innermost frame calls the target: the only static
    step is the uncovered call (§AR-code-coverage-deep-navigation.2)."""

    sample: Sample
    #: The uncovered call out of the stack's innermost frame, then any step
    #: that stays inside the callee's source-level method, such as a factory
    #: stub reaching its constructor.
    edges: list[dict]
    #: Library frames from the test (or the outermost library frame) to the
    #: target along the stack, the uncovered call included.
    distance: int
    tested: bool

    @property
    def caller(self) -> int:
        return self.edges[0]["caller"]

    @property
    def target(self) -> int:
        return self.edges[-1]["callee"]

    @property
    def join_path_index(self) -> int:
        return len(self.sample.path) - 1

    def rank_key(self, graph: CallGraph) -> tuple:
        """Shortest first, a tested stack before an untested one, then the most
        records; the canonical ids keep the order stable."""
        return (
            self.distance,
            not self.tested,
            -self.sample.count,
            graph.methods[self.caller].canonical_id,
            self.sample.context_id,
        )


def _parse_ctx(ctx: str) -> list[tuple[int, int]]:
    """Return `(method_id, bci)` pairs from a context chain, root-first."""
    pairs: list[tuple[int, int]] = []
    for token in reversed(ctx.split("<")):
        method_part, _, bci_part = token.partition(":")
        try:
            pairs.append((int(method_part), int(bci_part or 0)))
        except ValueError:
            continue
    return pairs


def _sampled_profile(
        document: dict,
        graph: CallGraph,
        iprof_refs: dict[int, MethodRef],
) -> SampledProfile:
    """Map the sampled stacks of one `.iprof` onto static call-graph ids."""
    if "samplingProfiles" not in document:
        raise ProfileFormatError(
            "Profile has no samplingProfiles section. Re-collect the profile with "
            "the PGO harness tasks (nativeTestPGOSampling/runNativeTestPGO)."
        )

    profile = SampledProfile()
    for sample in _section_samples(document, "samplingProfiles", "sample", graph, iprof_refs):
        profile.total_sample_count += sample.count
        profile.context_count += 1
        profile.samples.append(sample)
        for static_id in {static_id for static_id, _ in sample.path}:
            profile.sample_counts[static_id] = (
                profile.sample_counts.get(static_id, 0) + sample.count
            )
    # The optional section shares the sampled `{ctx, records}` form
    # (§AR-code-coverage-deep-navigation.1).
    profile.contexts = list(
        _section_samples(document, "callingContexts", "context", graph, iprof_refs)
    )
    return profile


def _section_samples(
        document: dict,
        section: str,
        prefix: str,
        graph: CallGraph,
        iprof_refs: dict[int, MethodRef],
):
    """Each positively counted `{ctx, records}` entry of a section, root-first."""
    for context_index, entry in enumerate(document.get(section) or [], start=1):
        records: list = entry.get("records") or [0]
        count: int = sum(int(record) for record in records)
        if count <= 0:
            continue
        full_path: list[tuple[MethodRef, int]] = []
        path: list[tuple[int, int]] = []
        path_full_indexes: list[int] = []
        for method_id, bci in _parse_ctx(entry.get("ctx", "")):
            ref: MethodRef | None = iprof_refs.get(method_id)
            if ref is None:
                continue
            full_path.append((ref, bci))
            static_id: int | None = resolve_graph_id(graph, ref)
            if static_id is not None and (not path or path[-1][0] != static_id):
                path.append((static_id, bci))
                path_full_indexes.append(len(full_path) - 1)
        yield Sample(
            context_id=f"{prefix}-{context_index}",
            raw_context=entry.get("ctx", ""),
            path=path,
            full_path=full_path,
            path_full_indexes=path_full_indexes,
            count=count,
        )


def sampled_profile_from_document(
        document: dict,
        graph: CallGraph,
        iprof_refs: dict[int, MethodRef],
        profile_path: str,
) -> SampledProfile:
    """Map an already parsed `.iprof`, normalizing malformed content to one error."""
    try:
        return _sampled_profile(document, graph, iprof_refs)
    except ProfileFormatError:
        raise
    except (KeyError, TypeError, ValueError) as error:
        raise ProfileFormatError(f"Malformed sampled profile '{profile_path}'.") from error


def load_sampled_profile(profile_path: str, graph: CallGraph) -> SampledProfile:
    """Load a sampled profile, normalizing malformed content to one error type."""
    document: dict = load_json_object(profile_path, "sampled profile")
    try:
        iprof_refs, _ = profile_tables(document)
    except (KeyError, TypeError, ValueError) as error:
        raise ProfileFormatError(f"Malformed sampled profile '{profile_path}'.") from error
    return sampled_profile_from_document(document, graph, iprof_refs, profile_path)


def _looks_like_framework_frame(ref: MethodRef) -> bool:
    return ref.owner.startswith(FRAMEWORK_TYPE_PREFIXES)


def _looks_like_existing_test_frame(ref: MethodRef) -> bool:
    if _looks_like_framework_frame(ref):
        return False
    simple_holder = ref.owner.rsplit(".", 1)[-1]
    return simple_holder.endswith(TEST_TYPE_SUFFIXES)


def _frame_prompt_quality(ref: MethodRef) -> int:
    if _looks_like_framework_frame(ref):
        return 0
    if _looks_like_existing_test_frame(ref):
        return 1
    return 2


def _existing_test_frame_index(full_path: list[tuple[MethodRef, int]]) -> int | None:
    for index, (ref, _) in enumerate(full_path):
        if _looks_like_existing_test_frame(ref):
            return index
    return None


@dataclass
class RouteMap:
    distance: dict[int, int] = field(default_factory=dict)
    previous: dict[int, tuple[int, dict] | None] = field(default_factory=dict)
    payload: dict[int, object] = field(default_factory=dict)


def execution_status(
        graph: CallGraph,
        jacoco_methods: dict[str, JacocoMethodCoverage],
) -> dict[int, bool]:
    """Whether JaCoCo reports each graph method covered; absent when it cannot say.

    A method JaCoCo does not report takes the status of the source-level method
    it stands for — a factory stub its constructor's, a generated lambda class
    its creator's (§AR-code-coverage-deep-navigation.2).
    """
    executed: dict[int, bool] = {}
    for static_id, ref in graph.methods.items():
        coverage: JacocoMethodCoverage | None = (
            jacoco_methods.get(ref.canonical_id)
            or jacoco_methods.get(translated_ref(static_id, graph).canonical_id)
        )
        if coverage is not None:
            executed[static_id] = coverage.covered
    return executed


def _multi_source_routes(
        graph: CallGraph,
        seeds: list[tuple[int, tuple, object]],
        executed: dict[int, bool],
) -> RouteMap:
    """Compute deterministic shortest semantic paths from ranked source methods.

    A route crosses one uncovered method, its last, and a covered method makes
    that last call (§AR-code-coverage-deep-navigation.2). A step that stays
    inside one source-level method, such as a factory stub reaching its
    constructor, is judged as part of that method. Among equally short routes,
    the one with fewer unobserved dispatch steps wins before seed rank does
    (§AR-code-coverage-deep-navigation.2.1).
    """
    routes = RouteMap()
    best_keys: dict[int, tuple[int, int, tuple]] = {}
    queue: list[tuple[int, int, tuple, str, int]] = []
    for static_id, seed_rank, payload in seeds:
        if executed.get(static_id) is False:
            continue
        candidate_key: tuple[int, int, tuple] = (0, 0, seed_rank)
        if static_id in best_keys and best_keys[static_id] <= candidate_key:
            continue
        best_keys[static_id] = candidate_key
        routes.distance[static_id] = 0
        routes.previous[static_id] = None
        routes.payload[static_id] = payload
        heapq.heappush(queue, (0, 0, seed_rank, graph.methods[static_id].canonical_id, static_id))

    while queue:
        distance, unobserved, seed_rank, _, current = heapq.heappop(queue)
        if best_keys.get(current) != (distance, unobserved, seed_rank):
            continue
        current_ref_id: str = translated_ref(current, graph).canonical_id
        current_status: bool | None = executed.get(current)
        for edge in graph.adjacency.get(current, []):
            # A functional-interface call site names no callee of its own, so
            # routing through it invents a reachability claim
            # (§AR-code-coverage-improvement.4.2.1).
            if edge["kind"] == "dispatch":
                continue
            callee: int = edge["callee"]
            semantic_step: int = int(
                current_ref_id
                != translated_ref(callee, graph).canonical_id
            )
            if semantic_step and current_status is False:
                continue
            if semantic_step and executed.get(callee) is False and current_status is not True:
                continue
            candidate_distance: int = distance + semantic_step
            candidate_unobserved: int = unobserved + int(edge.get("unobserved", False))
            candidate_key = (candidate_distance, candidate_unobserved, seed_rank)
            if callee in best_keys and best_keys[callee] <= candidate_key:
                continue
            best_keys[callee] = candidate_key
            routes.distance[callee] = candidate_distance
            routes.previous[callee] = (current, edge)
            routes.payload[callee] = routes.payload[current]
            heapq.heappush(
                queue,
                (
                    candidate_distance,
                    candidate_unobserved,
                    seed_rank,
                    graph.methods[callee].canonical_id,
                    callee,
                ),
            )
    return routes


def sample_routes(
        graph: CallGraph,
        profile: SampledProfile,
        executed: dict[int, bool],
) -> RouteMap:
    seeds: list[tuple[int, tuple, object]] = []
    for sample in profile.samples:
        test_index: int | None = _existing_test_frame_index(sample.full_path)
        for path_index, (static_id, _) in enumerate(sample.path):
            full_index: int = sample.path_full_indexes[path_index]
            join_after_test: bool = test_index is None or full_index >= test_index
            # Distance is compared before this seed rank. Prompt quality only
            # breaks ties between equally short sampled routes.
            seed_rank: tuple = (
                0 if join_after_test else 1,
                -_frame_prompt_quality(graph.methods[static_id]),
                -sample.count,
                graph.methods[static_id].canonical_id,
                sample.context_id,
                path_index,
            )
            seeds.append((static_id, seed_rank, (sample, path_index)))
    return _multi_source_routes(graph, seeds, executed)


def _innermost_test_frame_index(
        full_path: list[tuple[MethodRef, int]],
        frames: FrameKinds,
) -> int | None:
    for index in range(len(full_path) - 1, -1, -1):
        if frames.is_test(full_path[index][0]):
            return index
    return None


def _recorded_distance(
        sample: Sample,
        graph: CallGraph,
        test_index: int | None,
        frames: FrameKinds,
) -> int:
    """Library frames below the innermost test frame — or the whole stack's,
    when it holds none — consecutive frames of one source-level method counted
    once, plus the uncovered call. Any other frame adds nothing
    (§AR-code-coverage-deep-navigation.2.2).

    A frame counts as the method a route names it by: a lambda body or class by
    its creator, a factory stub by its constructor.
    """
    start: int = test_index + 1 if test_index is not None else 0
    library_frames: int = 0
    last: str | None = None
    for ref, _ in sample.full_path[start:]:
        static_id: int | None = resolve_graph_id(graph, ref)
        shown: MethodRef = translated_ref(static_id, graph) if static_id is not None else ref
        if not frames.is_library(shown):
            continue
        if shown.canonical_id != last:
            library_frames += 1
            last = shown.canonical_id
    return library_frames + 1


def _free_extensions(graph: CallGraph, call: dict) -> list[list[dict]]:
    """The call, and the call followed by every step that stays inside its
    callee's source-level method: such a step costs no distance, as in sampled
    route search (§AR-code-coverage-deep-navigation.2)."""
    callee_ref_id: str = translated_ref(call["callee"], graph).canonical_id
    extensions: list[list[dict]] = [[call]]
    seen: set[int] = {call["callee"]}
    for edges in extensions:
        for edge in graph.adjacency.get(edges[-1]["callee"], []):
            if edge["kind"] == "dispatch" or edge["callee"] in seen:
                continue
            if translated_ref(edge["callee"], graph).canonical_id != callee_ref_id:
                continue
            seen.add(edge["callee"])
            extensions.append(edges + [edge])
    return extensions


def recorded_routes(
        graph: CallGraph,
        profile: SampledProfile,
        executed: dict[int, bool],
        frames: FrameKinds,
) -> dict[int, list[RecordedRoute]]:
    """Every callee of a recorded stack's innermost frame, best route first.

    The innermost frame is a covered caller; the stack proves how a test
    reaches it, and the call into the callee is the only static step
    (§AR-code-coverage-deep-navigation.2). `frames` decides which frames are
    tests and which count toward the distance.
    """
    routes: dict[int, list[RecordedRoute]] = {}
    for sample in profile.contexts:
        # The recorded method must itself be the innermost frame; a stack whose
        # leaf the graph does not know would stand for its caller.
        if not sample.path or sample.path_full_indexes[-1] != len(sample.full_path) - 1:
            continue
        leaf: int = sample.path[-1][0]
        if executed.get(leaf) is not True:
            continue
        test_index: int | None = _innermost_test_frame_index(sample.full_path, frames)
        distance: int = _recorded_distance(sample, graph, test_index, frames)
        leaf_ref_id: str = translated_ref(leaf, graph).canonical_id
        for edge in graph.adjacency.get(leaf, []):
            if edge["kind"] == "dispatch":
                continue
            if translated_ref(edge["callee"], graph).canonical_id == leaf_ref_id:
                continue
            for edges in _free_extensions(graph, edge):
                routes.setdefault(edges[-1]["callee"], []).append(
                    RecordedRoute(sample, edges, distance, test_index is not None)
                )
    for candidates in routes.values():
        candidates.sort(key=lambda candidate: candidate.rank_key(graph))
    return routes


def public_entry_routes(
        graph: CallGraph,
        inventory_refs: list[MethodRef],
        executed: dict[int, bool],
) -> RouteMap:
    """Routes from the public entries existing tests already run.

    §AR-code-coverage-deep-navigation.2
    """
    seeds: list[tuple[int, tuple, object]] = []
    seen: set[int] = set()
    for ref in inventory_refs:
        static_id: int | None = resolve_graph_id(graph, ref)
        if static_id is None or static_id in seen or executed.get(static_id) is not True:
            continue
        seen.add(static_id)
        seeds.append((static_id, (ref.canonical_id,), static_id))
    return _multi_source_routes(graph, seeds, executed)


def route_to(target_id: int, routes: RouteMap) -> tuple[list[int], list[dict]]:
    if target_id not in routes.distance:
        return [], []
    path: list[int] = [target_id]
    edges: list[dict] = []
    current: int = target_id
    while routes.previous.get(current) is not None:
        previous_edge = routes.previous[current]
        if previous_edge is None:
            break
        previous, edge = previous_edge
        path.append(previous)
        edges.append(edge)
        current = previous
    path.reverse()
    edges.reverse()
    return path, edges


def observed_contexts(profile: SampledProfile, graph: CallGraph) -> list[dict]:
    contexts: list[dict] = []
    for sample in sorted(profile.samples, key=lambda item: (-item.count, item.context_id)):
        contexts.append({
            "id": sample.context_id,
            "sampleCount": sample.count,
            "rawContext": sample.raw_context,
            "fullPath": [ref.canonical_id for ref, _ in sample.full_path],
            "mappedPath": [format_static_id(static_id, graph) for static_id, _ in sample.path],
        })
    return contexts


def observed_methods(
        profile: SampledProfile,
        graph: CallGraph,
        jacoco_methods: dict[str, JacocoMethodCoverage],
) -> list[dict]:
    methods: list[dict] = []
    for static_id, count in profile.sample_counts.items():
        ref: MethodRef = graph.methods[static_id]
        coverage: JacocoMethodCoverage | None = jacoco_methods.get(ref.canonical_id)
        methods.append({
            "id": ref.canonical_id,
            "sampleCount": count,
            "jacocoStatus": coverage.status if coverage is not None else "unknown",
        })
    methods.sort(key=lambda item: (-item["sampleCount"], item["id"]))
    return methods
