#!/usr/bin/env python3
"""CloudLib client-test-harness knowledge-base checker.

Validates docs/kb-uitest against five rules (see _index.md):
  1. index completeness — every kb-uitest topic file is linked from _index.md, no dead links
  2. coverage           — every package containing .java under the four harness roots has a
                          _manifest.yaml entry whose files exist; every dev.vfyjxf.cloudlib /
                          dev.vfyjxf.nimbus FQN in the KB exists in the source tree; unknown
                          simple type names warn
  3. density budget     — no kb-uitest topic file exceeds MAX_BYTES
  4. duplication        — no file pair shares more than MAX_OVERLAP of 8-word shingles
  5. scenario validity  — every `scenario:name` token resolves to a real
                          @ClientScenario/@MpScenario name under the roots

There are no <!-- sample: --> markers in this set; the scenarios are the samples.

Exit code 0 = PASS, 1 = FAIL. Pure stdlib, no dependencies.
"""

import re
import sys
from itertools import combinations
from pathlib import Path

REPO = Path(__file__).resolve().parents[3]
KB = REPO / "docs" / "kb-uitest"

# The harness spans three CloudLib source sets plus the consumer's dev tree. FQN
# existence resolves against the roots: a full dev.vfyjxf.cloudlib... name maps
# onto a .java path under any CloudLib source set, a dev.vfyjxf.nimbus... name
# under NimbusProjection/src/dev/java.
CLOUDLIB_ROOTS = (
    REPO / "src" / "uitestMod" / "java",
    REPO / "src" / "uitestModEntry" / "java",
    REPO / "src" / "uitest" / "java",
)
NIMBUS_ROOT = REPO.parent / "NimbusProjection" / "src" / "dev" / "java"
ROOTS = CLOUDLIB_ROOTS + (NIMBUS_ROOT,)

MAX_BYTES = 8192
MAX_OVERLAP = 0.15
SHINGLE_WORDS = 8

TOPIC_RE = re.compile(r"^\d{2}-[a-z-]+\.md$")
LINK_RE = re.compile(r"\]\((\d{2}-[a-z-]+\.md)\)")
NIMBUS_FQN_RE = re.compile(r"\bdev\.vfyjxf\.nimbus\.(?:[A-Za-z_][A-Za-z0-9_]*\.)*[A-Z][A-Za-z0-9_]*\b")
CLOUDLIB_FQN_RE = re.compile(r"\bdev\.vfyjxf\.cloudlib\.(?:[A-Za-z_][A-Za-z0-9_]*\.)*[A-Z][A-Za-z0-9_]*\b")
SCENARIO_TOKEN_RE = re.compile(r"`scenario:([A-Za-z0-9_.\-]+)`")
SCENARIO_DECL_RE = re.compile(r"@(?:ClientScenario|MpScenario)\s*\([^)]*\bname\s*=\s*\"([^\"]+)\"")
DECL_RE = re.compile(r"\b(?:class|interface|enum|record|@interface)\s+([A-Z][A-Za-z0-9_]*)")

failures = []
warnings = []


def fail(message):
    failures.append(message)


def warn(message):
    warnings.append(message)


def resolves(fqn):
    if fqn.startswith("dev.vfyjxf.nimbus."):
        return (NIMBUS_ROOT / (fqn.replace(".", "/") + ".java")).exists()
    return any((root / (fqn.replace(".", "/") + ".java")).exists() for root in CLOUDLIB_ROOTS)


def load_source_types():
    names = set()
    for root in ROOTS:
        for path in root.rglob("*.java"):
            for match in DECL_RE.finditer(path.read_text(encoding="utf-8", errors="replace")):
                names.add(match.group(1))
    return names


def load_scenarios():
    names = set()
    for root in ROOTS:
        for path in root.rglob("*.java"):
            names.update(SCENARIO_DECL_RE.findall(path.read_text(encoding="utf-8", errors="replace")))
    return names


def declared_packages():
    packages = set()
    for root in ROOTS:
        for path in root.rglob("*.java"):
            if path.name == "package-info.java":
                continue
            packages.add(str(path.parent.relative_to(root)).replace("/", "."))
    return packages


def shingles(text):
    words = re.findall(r"[\w\u4e00-\u9fff]+", re.sub(r"```.*?```", "", text, flags=re.S))
    return {" ".join(words[i:i + SHINGLE_WORDS]) for i in range(max(1, len(words) - SHINGLE_WORDS + 1))}


def check_index(topic_files):
    index = (KB / "_index.md").read_text(encoding="utf-8")
    linked = set(LINK_RE.findall(index))
    for name in topic_files:
        if name not in linked:
            fail(f"index: {name} is not linked from _index.md")
    for name in sorted(linked - topic_files):
        fail(f"index: _index.md links to missing file {name}")


def check_coverage(topic_files, source_types):
    manifest = {}
    for line in (KB / "_manifest.yaml").read_text(encoding="utf-8").splitlines():
        line = line.split("#", 1)[0].strip()
        if not line or ":" not in line:
            continue
        package, files = line.split(":", 1)
        manifest[package.strip()] = {f.strip() for f in files.split(",") if f.strip()}

    for package in sorted(declared_packages()):
        if package not in manifest:
            fail(f"coverage: package {package} has no _manifest.yaml entry")
        elif not manifest[package] <= topic_files:
            fail(f"coverage: {package} maps to missing files {manifest[package] - topic_files}")

    for path in topic_files:
        text = (KB / path).read_text(encoding="utf-8")
        for token in sorted(set(NIMBUS_FQN_RE.findall(text.replace("`", "")))):
            if not resolves(token):
                fail(f"coverage: {path} references non-existent FQN {token}")
        for token in sorted(set(CLOUDLIB_FQN_RE.findall(text.replace("`", "")))):
            if not resolves(token):
                fail(f"coverage: {path} references non-existent CloudLib FQN {token}")
        for token in sorted({m for m in re.findall(r"`([A-Z][A-Za-z0-9_]*)`", text)}):
            if token not in source_types:
                warn(f"coverage: {path} mentions type {token} not declared in the harness roots (verify or drop)")


def check_budget(topic_files):
    for name in topic_files:
        size = (KB / name).stat().st_size
        if size > MAX_BYTES:
            fail(f"budget: {name} is {size} bytes (max {MAX_BYTES})")


def check_duplication(topic_files):
    texts = {name: (KB / name).read_text(encoding="utf-8") for name in topic_files}
    sets = {name: shingles(text) for name, text in texts.items()}
    for a, b in combinations(sorted(topic_files), 2):
        if not sets[a] or not sets[b]:
            continue
        overlap = len(sets[a] & sets[b]) / min(len(sets[a]), len(sets[b]))
        if overlap > MAX_OVERLAP:
            shared = max(sets[a] & sets[b], key=len, default="")
            fail(f"duplication: {a} vs {b} overlap {overlap:.0%} (e.g. \"{shared[:60]}\") — replace with a link")


def check_scenarios(topic_files, scenarios):
    for name in topic_files:
        text = (KB / name).read_text(encoding="utf-8")
        for token in sorted(set(SCENARIO_TOKEN_RE.findall(text))):
            if token not in scenarios:
                fail(f"scenario: {name} references unknown scenario {token}")


def main():
    topic_files = {p.name for p in KB.glob("*.md") if TOPIC_RE.match(p.name)}
    if not topic_files:
        fail("index: no topic files found")
    source_types = load_source_types()
    scenarios = load_scenarios()

    check_index(topic_files)
    check_coverage(topic_files, source_types)
    check_budget(topic_files)
    check_duplication(topic_files)
    check_scenarios(topic_files, scenarios)

    for warning in warnings:
        print(f"WARN  {warning}")
    for failure in failures:
        print(f"FAIL  {failure}")
    print(f"{'PASS' if not failures else 'FAIL'} — {len(topic_files)} topic files, "
          f"{len(failures)} failures, {len(warnings)} warnings")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
