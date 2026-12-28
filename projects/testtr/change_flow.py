"""Find what a change affects, run those scenarios and list coverage gaps. Never calls a model. Python 3.10+."""
import argparse
import json
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET

import orchestrate as flow

SELECT = "dev.testtr:testtr-maven-plugin:0.1.0-SNAPSHOT:select"
REQUIREMENT = re.compile(r'^\s*Gereksinim: ("(?:\\.|[^"\\])*")\.', re.M)


def read(path):
    return json.loads(path.read_text(encoding="utf-8"))


def fork_point(module, base):
    """Compare with the common ancestor, so newer commits on the base branch are not seen as this change."""
    if base.startswith("-"):
        raise ValueError("Invalid base revision")
    try:
        return flow.git(module, "merge-base", base, "HEAD").decode().strip()
    except subprocess.CalledProcessError:
        raise ValueError("The base revision is unknown or shares no history with HEAD; "
                         "a shallow checkout must fetch it first") from None


def run(module, base, timeout, options, log):
    """Return the Maven exit code (None after a timeout) and the fresh impact report, if one was written."""
    with tempfile.TemporaryDirectory() as directory:
        # Outside target, so a failed clean cannot leave an older report to be read.
        impact = Path(directory) / "impact.json"
        try:
            code = flow.run_tests(module, timeout, [*options, f"-Dtesttr.impactBase={base}",
                                                    f"-Dtesttr.impactReport={impact}"],
                                  ("clean", SELECT, "test"), log)
        except subprocess.TimeoutExpired:
            code = None
        return code, read(impact) if impact.is_file() else None


def outcome(results):
    if len(results) != 1 or results[0]["status"] == "missing-or-ambiguous-evidence":
        return {"outcome": "not-run"}
    row = results[0]
    if row["status"] != "passed":
        return {"outcome": "failed", **{k: row[k] for k in ("evidenceCode", "location") if row.get(k)}}
    return {"outcome": "unstable" if row.get("retryFailure") else "passed"}


def open_requirements(module):
    """Approved requirements that no scenario refers to."""
    source = module / "src/test"
    if not (source / "requirements.json").exists():
        return []
    linked = {json.loads(name) for file in (source / "testtr").rglob("*.testtr")
              for name in REQUIREMENT.findall(file.read_text(encoding="utf-8"))}
    return [{key: r[key] for key in ("id", "version", "text")} for r in read(source / "requirements.json")["requirements"]
            if r["status"] == "approved" and r["id"] not in linked]


def pages_with_objects(module):
    registry = module / "src/test/registry"
    files = sorted(registry.glob("*.json")) if registry.is_dir() else [registry.with_suffix(".json")]
    return {name for file in files for name, page in read(file).get("pages", {}).items() if page.get("objects")}


def next_step(gap, known, requirements):
    if gap["page"] is None:
        return "add-registry-page"
    if gap["page"] not in known:
        return "add-registry-objects"
    return "draft-ready" if requirements else "add-requirement"


def execute(module, base, timeout, options, log):
    revision = fork_point(module, base)
    code, impact = run(module, revision, timeout, options, log)
    if impact is None and code is not None:
        raise ValueError("Impact analysis did not finish; see the Maven log")
    impact = impact or {"mode": None, "changedFiles": [], "fallbackReasons": [], "selected": [], "coverageGaps": []}
    # A killed run may leave a partial XML file, so its results are not trusted.
    cases = flow.evidence(module) if code is not None and impact["selected"] else []
    scenarios = [{**{key: s[key] for key in ("scenarioId", "source", "name", "reasons")},
                  **outcome([c for c in cases if c["class"].split(".")[-1] == s["scenarioId"]])}
                 for s in impact["selected"]]
    gaps, requirements = impact["coverageGaps"], []
    if gaps:
        requirements, known = open_requirements(module), pages_with_objects(module)
        gaps = [{**gap, "nextStep": next_step(gap, known, requirements)} for gap in gaps]
    reasons = []
    if code is None:
        reasons.append("timeout")
    elif code or any(s["outcome"] != "passed" for s in scenarios):
        reasons.append("build-or-test-failure")
    if impact["mode"] == "all" and not scenarios:
        reasons.append("no-scenario")
    if gaps:
        reasons.append("coverage-gap")
    return {"schemaVersion": 1, "status": "review" if reasons else "verified", "reasons": reasons,
            "baseRevision": revision, "mavenExitCode": code, "selection": impact["mode"],
            "changedFiles": impact["changedFiles"], "fallbackReasons": impact["fallbackReasons"],
            "scenarios": scenarios, "coverageGaps": gaps, "requirementsWithoutScenario": requirements}


REASONS = {
    "timeout": "Koşum zaman aşımına uğradı; test sonuçları kullanılmadı.",
    "build-or-test-failure": "Derleme veya test başarısız oldu ya da seçilen bir senaryonun sonucu yok.",
    "no-scenario": "Değişikliği sınayacak hiçbir TestTR senaryosu yok.",
    "coverage-gap": "Etkilenen bazı sayfa veya route'ların senaryosu yok.",
}
OUTCOMES = {"passed": "Geçti", "failed": "Başarısız", "unstable": "Kararsız: yeniden denemede geçti", "not-run": "Sonuç yok"}
STEPS = {
    "add-registry-page": "Önce sayfayı Registry'ye ekle.",
    "add-registry-objects": "Önce sayfanın objelerini React taraması veya Discovery ile bul.",
    "add-requirement": "Senaryosu olmayan onaylı gereksinim yok. Bu sayfa için bir gereksinim yaz ve onayla.",
    "draft-ready": "Registry hazır. Aşağıdaki gereksinimlerden biri bu sayfayı anlatıyorsa taslak üretilebilir.",
}


def block(value):
    return "\n".join("    " + line for line in value.strip().splitlines())


def markdown(report):
    parts = ["# Değişiklik koşum raporu",
             "Sonuç: " + ("doğrulandı" if report["status"] == "verified" else "inceleme gerekiyor")]
    parts += ["- " + REASONS[reason] for reason in report["reasons"]]
    parts.append(f"Temel revizyon: {report['baseRevision']}. Değişen dosya: {len(report['changedFiles'])}.")
    if report["fallbackReasons"]:
        parts += ["## Bütün senaryoların seçilme nedeni", block("\n".join(report["fallbackReasons"]))]
    parts.append("## Senaryolar")
    if not report["scenarios"]:
        parts.append("Senaryo çalıştırılmadı.")
    for row in report["scenarios"]:
        where = [row[key] for key in ("location", "evidenceCode") if key in row]
        reasons = [reason for reason in row["reasons"] if reason not in report["fallbackReasons"]]
        parts += [f"### {OUTCOMES[row['outcome']]}: {row['name']}",
                  block("\n".join([row["source"], *where, *reasons]))]
    if report["coverageGaps"]:
        parts.append("## Kapsam boşlukları")
        for gap in report["coverageGaps"]:
            parts += [f"### {gap['page'] or gap['route']}", block("\n".join(gap["files"])), STEPS[gap["nextStep"]]]
        if report["requirementsWithoutScenario"]:
            parts.append("## Senaryosu olmayan onaylı gereksinimler")
            parts.append("Gereksinim kataloğu sayfa bilgisi taşımaz; hangisinin boşluğu kapattığına sen karar ver.")
            for row in report["requirementsWithoutScenario"]:
                parts += [f"{row['id']}, sürüm {row['version']}:", block(row["text"])]
    return "\n\n".join(parts) + "\n"


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("module", type=Path)
    parser.add_argument("--base", default="HEAD", help="branch or revision the change started from")
    parser.add_argument("--timeout", type=int, default=600, help="seconds, 1-3600")
    parser.add_argument("--maven-arg", action="append", default=[], help="repeatable, e.g. --maven-arg=-Pselenium")
    args = parser.parse_args()
    if not 1 <= args.timeout <= 3600:
        parser.error("--timeout must be between 1 and 3600")
    module = args.module.resolve()
    output = module / "target/testtr-change.json"
    for suffix in (".json", ".md", ".log"):
        output.with_suffix(suffix).unlink(missing_ok=True)
    with tempfile.TemporaryDirectory() as directory:
        # Maven cleans target, so its log is moved there afterwards.
        log = Path(directory) / "maven.log"
        try:
            with log.open("wb") as stream:
                report = execute(module, args.base, args.timeout, args.maven_arg, stream)
        except (OSError, ValueError, KeyError, ET.ParseError) as error:
            parser.exit(2, f"The change was not evaluated: {error}\n{output.with_suffix('.log')}\n")
        finally:
            output.parent.mkdir(exist_ok=True)
            shutil.copyfile(log, output.with_suffix(".log"))
    output.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    output.with_suffix(".md").write_text(markdown(report), encoding="utf-8")
    print(report["status"], *report["reasons"])
    print(f"{len(report['scenarios'])} scenarios, {len(report['coverageGaps'])} coverage gaps")
    print(output.with_suffix(".md"))
    raise SystemExit(0 if report["status"] == "verified" else 1)
