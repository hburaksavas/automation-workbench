"""Run AI drafts in a disposable module copy and report how the UI compares. Python 3.10+."""
import argparse
import json
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET

import orchestrate as flow

MISMATCH = {"ASSERTION_MISMATCH", "URL_MISMATCH"}


def text(path):
    return path.read_text(encoding="utf-8")


def load(module, batch):
    """Return the manifest drafts and the current requirements they were validated against."""
    manifest = json.loads(text(batch / "manifest.json"))
    catalog = (module / "src/test/requirements.json").read_bytes()
    if flow.digest(catalog) != manifest["requirementsSha256"]:
        raise ValueError("Requirements changed after these drafts were generated")
    # Another preparation operation could change what these drafts test.
    helpers = module / "src/test/helpers.json"
    if (manifest.get("helpersSha256") and any("verisi gereklidir" in d["source"] for d in manifest["drafts"])
            and (not helpers.exists() or flow.digest(helpers.read_bytes()) != manifest["helpersSha256"])):
        raise ValueError("Data preparation operations changed after these drafts were generated")
    for number, draft in enumerate(manifest["drafts"], 1):
        if text(batch / f"draft-{number}.testtr") != draft["source"].replace("\r\n", "\n"):
            raise ValueError(f"draft-{number}.testtr differs from the validated draft")
    return manifest, {r["id"]: r for r in json.loads(catalog)["requirements"]}


def observations(module):
    """Index primary test results by draft file name."""
    found = {}
    for file in sorted((module / "target/surefire-reports").glob("TEST-*.xml")):
        for case in ET.parse(file).iter("testcase"):
            metadata = [json.loads(line[7:]) for line in case.findtext("system-out", "").splitlines()
                        if line.startswith("TESTTR ")]
            if len(metadata) == 1:
                found.setdefault(metadata[0]["source"], []).append((case, metadata[0]))
    return found


def judge(name, draft, results, registry_hash):
    if len(results) != 1:
        return {"outcome": "not-run"}
    case, metadata = results[0]
    if metadata["registrySha256"] != registry_hash:
        return {"outcome": "stale-registry"}
    if (metadata.get("requirement"), metadata.get("requirementVersion")) != (draft["requirement"], draft["version"]):
        return {"outcome": "not-run"}
    problems = [e for e in case if e.tag in ("failure", "error", "skipped", "flakyFailure", "flakyError")]
    if not problems:
        return {"outcome": "passed"}
    row = {"outcome": "inconclusive"}
    if len(problems) != 1 or problems[0].tag != "failure":
        return row
    message = problems[0].get("message", "")
    code = re.search(r"\[TESTTR_DIAGNOSTIC:([A-Z_]+)]$", message)
    line = re.match(re.escape(name) + r":(\d+)\b", message)
    if code:
        row["evidenceCode"] = code[1]
        if code[1] in MISMATCH:
            row["outcome"] = "ui-mismatch"
    if line:
        row["line"] = int(line[1])
        row["step"] = draft["source"].splitlines()[row["line"] - 1].strip()
    # The runtime omits this cause when it redacts secrets.
    observed = re.search(r"^Caused by: dev\.testtr\.runtime\.UiFailure: (.+)$", problems[0].text or "", re.M)
    if observed:
        row["observation"] = observed[1].strip()
    return row


def run(module, batch, count, timeout, options):
    """Return the Maven exit code (None after a timeout) and the results by draft file name."""
    with tempfile.TemporaryDirectory() as directory:
        work = Path(directory)
        shutil.copy(module / "pom.xml", work)
        scenarios = module / "src/test/testtr"
        shutil.copytree(module / "src", work / "src",
                        ignore=lambda path, names: names if Path(path) == scenarios else [])
        target = work / "src/test/testtr"
        target.mkdir(parents=True, exist_ok=True)
        for number in range(1, count + 1):
            shutil.copy(batch / f"draft-{number}.testtr", target)
        try:
            exit_code = flow.run_tests(work, timeout, [*options, "-Dtest=Scenario_*Test"])
        except subprocess.TimeoutExpired:
            # A killed run may leave a partial XML file, so its results are not trusted.
            return None, {}
        return exit_code, observations(work)


def execute(module, batch, timeout, options):
    manifest, requirements = load(module, batch)
    count = len(manifest["drafts"])
    # A batch may contain only questions about the requirements.
    exit_code, found = run(module, batch, count, timeout, options) if count else (None, {})
    rows = []
    for number, draft in enumerate(manifest["drafts"], 1):
        name = f"draft-{number}.testtr"
        rows.append({"draft": name, "requirement": draft["requirement"], "version": draft["version"],
                     "requirementText": requirements[draft["requirement"]]["text"],
                     "rationale": draft["rationale"], "source": draft["source"],
                     **judge(name, draft, found.get(name, []), manifest["registrySha256"])})
    return {"schemaVersion": 1, "status": "review", "mavenExitCode": exit_code, "timedOut": bool(count) and exit_code is None,
            "approvedRequirements": sorted(k for k, r in requirements.items() if r["status"] == "approved"),
            "requirementsSha256": manifest["requirementsSha256"], "registrySha256": manifest["registrySha256"],
            "drafts": rows, "review": manifest["review"]}


LABELS = {
    "passed": "Geçti",
    "ui-mismatch": "Arayüz beklenen sonuçla uyuşmuyor",
    "inconclusive": "Belirsiz: test tamamlanamadı",
    "not-run": "Çalıştırılamadı",
    "stale-registry": "Registry taslaktan sonra değişmiş",
}


def block(value):
    return "\n".join("    " + line for line in value.strip().splitlines())


def markdown(report):
    parts = ["# AI taslak koşum raporu",
             "Geçen bir taslak da inceleme gerektirir. Uyuşmazlığın nedeni uygulama, gereksinim veya "
             "taslağın yanlış beklentisi olabilir."]
    if report["timedOut"]:
        parts.append("Koşum zaman aşımına uğradı; sonuçlar kullanılmadı.")
    for row in report["drafts"]:
        parts += [f"## {row['draft']}: {LABELS[row['outcome']]}",
                  f"Gereksinim {row['requirement']}, sürüm {row['version']}:", block(row["requirementText"])]
        if "step" in row:
            parts += [f"Durduğu adım (satır {row['line']}, {row.get('evidenceCode', 'tanı kodu yok')}):",
                      block(row["step"])]
        if "observation" in row:
            parts += ["Gözlenen:", block(row["observation"])]
        parts += ["Gerekçe:", block(row["rationale"]), "Taslak:", block(row["source"])]
    if report["review"]:
        parts.append("## Taslak üretilmeyen inceleme maddeleri")
        for item in report["review"]:
            parts += [f"{item['requirement']}:", block(item["reason"])]
    return "\n\n".join(parts) + "\n"


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("module", type=Path)
    parser.add_argument("batch", type=Path, help="target/testtr-drafts/<id> directory")
    parser.add_argument("--timeout", type=int, default=600, help="seconds, 1-3600")
    parser.add_argument("--maven-arg", action="append", default=[], help="repeatable, e.g. --maven-arg=-Pselenium")
    args = parser.parse_args()
    if not 1 <= args.timeout <= 3600:
        parser.error("--timeout must be between 1 and 3600")
    batch = args.batch.resolve()
    try:
        report = execute(args.module.resolve(), batch, args.timeout, args.maven_arg)
    except (OSError, ValueError, KeyError, ET.ParseError) as error:
        parser.exit(2, f"Drafts were not evaluated: {error}\n")
    (batch / "run-report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    (batch / "run-report.md").write_text(markdown(report), encoding="utf-8")
    for row in report["drafts"]:
        print(row["draft"], row["outcome"])
    print(batch / "run-report.md")
    raise SystemExit(0 if all(row["outcome"] == "passed" for row in report["drafts"]) else 1)
