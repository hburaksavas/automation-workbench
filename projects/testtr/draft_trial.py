"""Prepare and measure a live AI draft trial. Never calls a model. Python 3.10+."""
import argparse
from collections import Counter
import json
from pathlib import Path
import re

from orchestrate import digest

ISSUES = {"wrong-expectation", "invented-rule", "duplicate", "wrong-steps", "other"}


def read(path):
    return json.loads(path.read_text(encoding="utf-8"))


def check(module):
    """List what testtr:draft would send with the default paths; reject unfinished requirements."""
    source = module / "src/test"
    approved = [r for r in read(source / "requirements.json")["requirements"] if r["status"] == "approved"]
    if not approved:
        raise ValueError("No approved requirement; set status to approved after reviewing the text")
    unfinished = [r["id"] for r in approved if re.search(r"<[^<>]+>", r["id"] + r["text"])]
    if unfinished:
        raise ValueError("Approved requirements still contain template placeholders: " + ", ".join(unfinished))
    registry = source / "registry" if (source / "registry").exists() else source / "registry.json"
    files = [registry] if registry.is_file() else sorted(registry.glob("*.json"))
    if not files:
        raise ValueError("No Registry file found")
    files += sorted((source / "testtr").rglob("*.testtr"))
    helpers = source / "helpers.json"
    data = {name: helper.get("valueDescription", "") for helper in (read(helpers).values() if helpers.exists() else ())
            for name in helper.get("provides", {})}
    return {"approvedRequirements": [r["id"] for r in approved], "dataNeeds": data,
            "files": [p.relative_to(module).as_posix() for p in files]}


def start(batch):
    """Create the review form for an executed batch, without replacing existing decisions."""
    report = read(batch / "run-report.json")
    form = {
        "schemaVersion": 1,
        "runReportSha256": digest((batch / "run-report.json").read_bytes()),
        "drafts": [{"draft": row["draft"], "requirement": row["requirement"], "outcome": row["outcome"],
                    "decision": "pending", "issue": None, "note": ""} for row in report["drafts"]],
        "questions": [{"requirement": row["requirement"], "reason": row["reason"], "decision": "pending"}
                      for row in report["review"]],
        "coverage": [{"requirement": name, "missingCases": None}
                     for name in report["approvedRequirements"]],
    }
    with (batch / "review.json").open("x", encoding="utf-8") as file:
        json.dump(form, file, ensure_ascii=False, indent=2)
    return batch / "review.json"


def validate(batch):
    report, form = read(batch / "run-report.json"), read(batch / "review.json")
    where = batch.name + ": "
    if form["runReportSha256"] != digest((batch / "run-report.json").read_bytes()):
        raise ValueError(where + "run report changed after the review started")
    if ([(r["draft"], r["requirement"], r["outcome"]) for r in form["drafts"]]
            != [(r["draft"], r["requirement"], r["outcome"]) for r in report["drafts"]]
            or [(r["requirement"], r["reason"]) for r in form["questions"]]
            != [(r["requirement"], r["reason"]) for r in report["review"]]
            or [r["requirement"] for r in form["coverage"]]
            != report["approvedRequirements"]):
        raise ValueError(where + "review rows do not match the run report")
    for row in form["drafts"] + form["questions"]:
        if row["decision"] not in ("pending", "accepted", "rejected"):
            raise ValueError(where + "decision must be pending, accepted or rejected")
    for row in form["drafts"]:
        if (row["decision"] == "rejected") != (row["issue"] is not None) or row["issue"] not in ISSUES | {None}:
            raise ValueError(where + row["draft"] + " needs an issue only when rejected: " + ", ".join(sorted(ISSUES)))
    for row in form["coverage"]:
        if row["missingCases"] is not None and (type(row["missingCases"]) != int or row["missingCases"] < 0):
            raise ValueError(where + "missingCases must be null or a non-negative integer")
    return form


def rate(part, whole):
    return round(part / whole, 3) if whole else None


def measure(directory):
    """Summarize every batch, so failed or unreviewed generations cannot be left out silently."""
    batches = sorted(p for p in directory.iterdir() if p.is_dir())
    if not batches:
        raise ValueError("No draft batches found")
    manifests = {p: read(p / "manifest.json") for p in batches if (p / "manifest.json").exists()}
    sources = {(m["origin"], m.get("requestedModel"), m["requirementsSha256"], m["registrySha256"],
                m.get("helpersSha256"), m["compilerVersion"])
               for m in manifests.values()}
    if len(sources) > 1:
        raise ValueError("Measure each origin, model, requirement, Registry, helpers and compiler version in its own directory")
    generated = sum(len(m["drafts"]) for m in manifests.values())
    forms = [validate(p) for p in manifests if (p / "review.json").exists()]
    drafts = [row for form in forms for row in form["drafts"]]
    questions = [row for form in forms for row in form["questions"]]
    coverage = [row for form in forms for row in form["coverage"]]
    decisions = Counter(row["decision"] for row in drafts)
    accepted, rejected = decisions["accepted"], decisions["rejected"]
    asked = Counter(row["decision"] for row in questions)
    missing = [row["missingCases"] for row in coverage]
    complete = (len(forms) == len(manifests) and decisions["pending"] == asked["pending"] == 0
                and None not in missing)
    origin, model, *_ = next(iter(sources), (None, None))
    return {
        "origin": origin, "model": model, "complete": complete,
        "batches": len(batches), "failedGenerations": len(batches) - len(manifests),
        "validOnFirstAttempt": sum(m["attempts"] == 1 for m in manifests.values()),
        "unreviewedBatches": len(manifests) - len(forms),
        "drafts": generated, "accepted": accepted, "rejected": rejected,
        "pending": generated - accepted - rejected,
        "acceptanceRate": rate(accepted, accepted + rejected),
        "issues": dict(Counter(row["issue"] for row in drafts if row["issue"])),
        "outcomes": dict(Counter(row["outcome"] for row in drafts)),
        "questions": len(questions), "usefulQuestionRate": rate(asked["accepted"], asked["accepted"] + asked["rejected"]),
        "missingCases": sum(missing) if complete else None,
        "coverageRate": rate(accepted, accepted + sum(missing)) if complete else None,
    }


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    for name, function in (("check", check), ("start", start), ("measure", measure)):
        command = commands.add_parser(name, help=function.__doc__)
        command.add_argument("path", type=Path)
        command.set_defaults(function=function)
    args = parser.parse_args()
    try:
        result = args.function(args.path.resolve())
    except FileExistsError:
        parser.exit(2, "review.json already exists; its decisions were kept\n")
    except (OSError, ValueError, KeyError, TypeError) as error:
        parser.exit(2, f"Trial data is not usable: {error}\n")
    print(result if isinstance(result, Path) else json.dumps(result, ensure_ascii=True, indent=2))
