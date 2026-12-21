"""Promote one reviewed CSS change in a trusted single-module TestTR project."""
import json
import os
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parent
JAR = ROOT.parent / "testtr-discovery/target/testtr-discovery-0.1.0-SNAPSHOT.jar"
MVN = ROOT / ("mvnw.cmd" if os.name == "nt" else "mvnw")


def discovery(*args):
    return json.loads(subprocess.check_output(["java", "-Dfile.encoding=UTF-8",
                                               "-Dstdout.encoding=UTF-8", "-jar", JAR, *args]))


def measured_policy(rules, rows, current_hash):
    expansion = rules["expansion"]
    minimum = expansion["minimumRegistries"]
    if type(minimum) is not int or minimum < 2:
        raise SystemExit("Expected at least two independent Registry versions")
    allowed = {page: list(names) for page, names in rules["allowedObjects"].items()
               if isinstance(names, list)}
    if len(allowed) != len(rules["allowedObjects"]):
        raise SystemExit("Invalid allowedObjects")
    added = []
    for page, names in expansion["eligibleObjects"].items():
        if not isinstance(names, list) or not all(isinstance(n, str) and n.strip() for n in names):
            raise SystemExit("Invalid eligibleObjects")
        for name in names:
            samples = [r for r in rows if r["page"] == page and r["name"] == name
                       and r["registryHash"] != current_hash]
            if len({r["registryHash"] for r in samples}) < minimum:
                continue
            if not all(r["decision"] == "accepted" and r["assessment"] == "correct"
                       and r["validation"] == "passed" and r["status"] == "locator-change"
                       for r in samples):
                continue
            if name not in allowed.setdefault(page, []):
                allowed[page].append(name)
                added.append({"page": page, "name": name, "samples": len(samples)})
    return dict(rules, allowedObjects=allowed), added


def promote(module, proposal, policy, review):
    registry = module / "src/test/registry.json"
    backup = registry.with_suffix(".json.bak")
    if registry.is_symlink() or registry.with_suffix("").exists() or backup.exists():
        raise SystemExit("Expected a single registry.json and no previous backup")
    inputs = {p: p.read_bytes() for p in (registry, proposal, policy, review)}
    rules = json.loads(inputs[policy])
    if rules.get("promote") is not True:
        raise SystemExit("Promotion disabled")
    if (review.parent / json.loads(inputs[review])["proposal"]).resolve() != proposal:
        raise SystemExit("Review belongs to another proposal")
    metrics = discovery("measure-locators", "--reviews", review)
    print(json.dumps(metrics["summary"]), flush=True)
    with TemporaryDirectory(dir=registry.parent) as directory:
        snapshot = Path(directory) / "next.json"
        effective = policy
        if "expansion" in rules:
            history = rules["expansion"]["reviews"]
            if not isinstance(history, list) or not history:
                raise SystemExit("Missing review history")
            files = [(policy.parent / filename).resolve() for filename in history]
            for file in files:
                inputs[file] = file.read_bytes()
                source = (file.parent / json.loads(inputs[file])["proposal"]).resolve()
                inputs[source] = source.read_bytes()
            measured = discovery("measure-locators", "--reviews", ",".join(map(str, files)))
            expanded, added = measured_policy(rules, measured["candidates"],
                                              json.loads(inputs[proposal])["registryHash"])
            effective = Path(directory) / "effective.json"
            effective.write_text(json.dumps(expanded), encoding="utf-8")
            inputs[effective] = effective.read_bytes()
            print(json.dumps({"expanded": added}), flush=True)
        args = ["apply-locator-policy", "--proposal", proposal, "--registry", registry,
                "--policy", effective, "--output"]
        result = discovery(*args, snapshot)
        selected = [d["id"] for d in result["decisions"] if d["decision"] == "selected"]
        if len(selected) != 1:
            raise SystemExit("Expected exactly one policy-approved change")
        candidate = next(c for c in metrics["candidates"] if c["id"] == selected[0])
        if (candidate["decision"], candidate["assessment"]) != ("accepted", "correct"):
            raise SystemExit("Candidate needs an accepted, correct review")
        expected = json.loads(inputs[registry])
        obj = expected["pages"][candidate["page"]]["objects"][candidate["name"]]
        updated = json.loads(snapshot.read_bytes())
        obj["css"] = updated["pages"][candidate["page"]]["objects"][candidate["name"]]["css"]
        if expected != updated:
            raise SystemExit("Unexpected changes outside CSS")
        trial = subprocess.run([MVN, "-f", module / "pom.xml", "-Pplaywright",
                                f"-Dtesttr.locatorProposal={proposal}",
                                f"-Dtesttr.locatorCandidate={selected[0]}", "clean", "test"], cwd=ROOT)
        reports = module / "target/surefire-reports"
        cases = [c for xml in reports.glob("TEST-*.xml") for c in ET.parse(xml).iter("testcase")]
        if trial.returncode or not cases or any(
                not c.get("classname", "").startswith("dev.testtr.generated.")
                or any(child.tag not in ("system-out", "system-err") for child in c)
                for c in cases):
            raise SystemExit("Trial failed or incomplete")
        fresh = Path(directory) / "fresh.json"
        check = discovery(*args, fresh)
        if (check["decisions"] != result["decisions"] or json.loads(fresh.read_bytes()) != expected
                or any(p.read_bytes() != data for p, data in inputs.items())):
            raise SystemExit("Inputs or validation changed during trial")
        with backup.open("xb") as out:
            out.write(inputs[registry])
        fresh.replace(registry)
        print(json.dumps({"promoted": selected[0], "tests": len(cases), "backup": str(backup)}))


if __name__ == "__main__":
    if len(sys.argv) != 5:
        raise SystemExit("Usage: promote_locator.py MODULE PROPOSAL POLICY REVIEW")
    promote(*(Path(arg).resolve() for arg in sys.argv[1:]))
