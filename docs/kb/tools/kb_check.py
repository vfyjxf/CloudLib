#!/usr/bin/env python3
"""CloudLib knowledge-base checker.

Validates docs/kb against five rules (see _index.md):
  1. index completeness — every kb topic file is linked from _index.md, no dead links
  2. coverage           — every api package containing .java has a _manifest.yaml entry
                          whose files exist; every dev.vfyjxf.cloudlib FQN in the KB
                          exists in the source tree; unknown simple type names warn
  3. density budget     — no kb topic file exceeds MAX_BYTES
  4. duplication        — no file pair shares more than MAX_OVERLAP of 8-word shingles
  5. sample markers     — every <!-- sample:Class#method --> resolves to a real
                          class and method under src/samples/java

Exit code 0 = PASS, 1 = FAIL. Pure stdlib, no dependencies.
"""

import re
import sys
from itertools import combinations
from pathlib import Path

REPO = Path(__file__).resolve().parents[3]
KB = REPO / "docs" / "kb"
API_ROOT = REPO / "src" / "main" / "java" / "dev" / "vfyjxf" / "cloudlib" / "api"
SAMPLES_ROOT = REPO / "src" / "samples" / "java"

MAX_BYTES = 8192
MAX_OVERLAP = 0.15
SHINGLE_WORDS = 8

TOPIC_RE = re.compile(r"^\d{2}-[a-z-]+\.md$")
LINK_RE = re.compile(r"\]\((\d{2}-[a-z-]+\.md)\)")
FQN_RE = re.compile(r"\bdev\.vfyjxf\.cloudlib\.[A-Za-z_][A-Za-z0-9_]*(?:\.[A-Z][A-Za-z0-9_]*)+\b")
SAMPLE_RE = re.compile(r"<!--\s*sample:([A-Za-z0-9_]+)#([A-Za-z0-9_]+)\s*-->")
DECL_RE = re.compile(r"\b(?:class|interface|enum|record|@interface)\s+([A-Z][A-Za-z0-9_]*)")

failures = []
warnings = []


def fail(message):
    failures.append(message)


def warn(message):
    warnings.append(message)


def load_source_types():
    names = set()
    for path in API_ROOT.rglob("*.java"):
        for match in DECL_RE.finditer(path.read_text(encoding="utf-8", errors="replace")):
            names.add(match.group(1))
    return names


def load_sample_methods():
    methods = {}
    for path in SAMPLES_ROOT.rglob("*.java"):
        text = path.read_text(encoding="utf-8", errors="replace")
        for match in re.finditer(r"\b([A-Za-z0-9_]+)\s*\([^;{]*\)\s*\{", text):
            methods.setdefault(path.stem, set()).add(match.group(1))
    return methods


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

    declared = set()
    for path in API_ROOT.rglob("*.java"):
        if path.name == "package-info.java":
            continue
        relative = path.parent.relative_to(API_ROOT.parent)
        declared.add("dev.vfyjxf.cloudlib." + str(relative).replace("/", "."))

    for package in sorted(declared):
        if package not in manifest:
            fail(f"coverage: package {package} has no _manifest.yaml entry")
        elif not manifest[package] <= topic_files:
            fail(f"coverage: {package} maps to missing files {manifest[package] - topic_files}")

    for path in topic_files:
        text = (KB / path).read_text(encoding="utf-8")
        for token in sorted(set(FQN_RE.findall(text.replace("`", "")))):
            if token not in declared and not (API_ROOT.parent / (token.replace(".", "/") + ".java")).exists():
                fail(f"coverage: {path} references non-existent FQN {token}")
        for token in sorted({m for m in re.findall(r"`([A-Z][A-Za-z0-9_]*)`", text)}):
            if token not in source_types:
                warn(f"coverage: {path} mentions type {token} not declared in api/** (verify or drop)")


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


def check_samples(topic_files, sample_methods):
    for name in topic_files:
        text = (KB / name).read_text(encoding="utf-8")
        for klass, method in SAMPLE_RE.findall(text):
            if klass not in sample_methods:
                fail(f"sample: {name} references missing samples class {klass}")
            elif method not in sample_methods[klass]:
                fail(f"sample: {name} references missing method {klass}#{method}")


def main():
    topic_files = {p.name for p in KB.glob("*.md") if TOPIC_RE.match(p.name)}
    if not topic_files:
        fail("index: no topic files found")
    source_types = load_source_types()
    sample_methods = load_sample_methods()

    check_index(topic_files)
    check_coverage(topic_files, source_types)
    check_budget(topic_files)
    check_duplication(topic_files)
    check_samples(topic_files, sample_methods)

    for warning in warnings:
        print(f"WARN  {warning}")
    for failure in failures:
        print(f"FAIL  {failure}")
    print(f"{'PASS' if not failures else 'FAIL'} — {len(topic_files)} topic files, "
          f"{len(failures)} failures, {len(warnings)} warnings")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
