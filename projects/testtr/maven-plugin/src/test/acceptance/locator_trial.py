"""Run after building TestTR (install) and Discovery (package), with Chrome installed."""
import json
import os
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
import xml.etree.ElementTree as ET

TESTTR = Path(__file__).resolve().parents[4]
DISCOVERY = TESTTR.parent / "testtr-discovery/target/testtr-discovery-0.1.0-SNAPSHOT.jar"
MAVEN = TESTTR / ("mvnw.cmd" if os.name == "nt" else "mvnw")


def run(args, cwd, success=True):
    result = subprocess.run(list(map(str, args)), cwd=cwd, stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, encoding="utf-8", errors="replace")
    if (result.returncode == 0) != success:
        raise AssertionError(result.stdout[-6000:])
    return result.stdout


def verify(module):
    # Reuse the consumer's normal lifecycle, including its Surefire configuration.
    (module / "pom.xml").write_bytes((TESTTR / "example-tests/pom.xml").read_bytes())
    src = module / "src/test"
    scenarios = src / "testtr"
    scenarios.mkdir(parents=True)
    source = scenarios / "trial.testtr"
    source.write_text('Senaryo: "Kaydet".\n"Demo" sayfası açılır.\n'
                      '"Save" düğmesi etkin olmalıdır.\nSenaryo sonu.\n'
                      'Senaryo: "Sayfa".\n"Demo" sayfası açılır.\nSenaryo sonu.\n', encoding="utf-8")
    page = module / "demo.html"
    markup = '<!doctype html><button data-testid="save">Save</button>'
    page.write_text(markup)
    registry = src / "registry.json"
    original = json.dumps({"pages": {"Demo": {"url": page.as_uri(), "objects": {
        "Save": {"type": "button", "css": "#old"}}}}})
    registry.write_text(original)
    jar = ["java", "-jar", DISCOVERY]
    maven = [MAVEN, "-f", module / "pom.xml", "-Pplaywright", "-Dtesttr.timeoutMillis=800"]
    run([*maven, "clean", "test"], TESTTR, success=False)
    reports = module / "target/surefire-reports"

    def cases():
        return [case for xml in reports.glob("TEST-*.xml") for case in ET.parse(xml).iter("testcase")]

    initial = cases()
    assert len(initial) == 2
    failed = [case for case in initial if case.find("failure") is not None]
    assert len(failed) == 1 and "ELEMENT_MISSING" in ET.tostring(failed[0], encoding="unicode")
    affected = failed[0].get("classname")
    run([*jar, "--url", page.as_uri(), "--headless", "true", "--duration", "1",
         "--output", "scan.json"], module)
    run([*jar, "suggest-registry", "--registry", registry, "--discovery", "scan.json",
         "--output", "proposal.json"], module)
    run([*jar, "validate-registry", "--proposal", "proposal.json", "--output", "validated.json"], module)
    candidate, = [c for c in json.loads((module / "validated.json").read_text(encoding="utf-8"))["candidates"]
                  if c["name"] == "Save"]
    trial = [*maven, "-Dtesttr.locatorProposal=" + str(module / "validated.json"),
             "-Dtesttr.locatorCandidate=" + candidate["id"], "clean", "test"]
    run(trial, TESTTR)
    repaired, = cases()
    assert repaired.get("classname") == affected and repaired.find("failure") is None
    run([*jar, "review-locators", "--proposal", "validated.json", "--output", "review.json"], module)
    review_path = module / "review.json"
    review = json.loads(review_path.read_text(encoding="utf-8"))
    review["reviews"][candidate["id"]].update(decision="accepted", assessment="correct")
    review_path.write_text(json.dumps(review), encoding="utf-8")
    metrics = json.loads(run([*jar, "measure-locators", "--reviews", "review.json"], module))
    assert metrics["summary"]["accepted"] == 1 and metrics["summary"]["incorrectRate"] == 0
    assert metrics["candidates"][0]["id"] == candidate["id"]
    page.write_text(markup.replace("<button ", "<button disabled "))
    run(trial, TESTTR, success=False)
    broken, = cases()
    assert broken.get("classname") == affected
    run([*maven, "dev.testtr:testtr-maven-plugin:0.1.0-SNAPSHOT:analyze"], TESTTR)
    report = json.loads((module / "target/testtr-analysis.json").read_text(encoding="utf-8"))
    case, = report["suites"][0]["testcases"]
    assert case["status"] == "failed" and case["analysis"]["category"] == "application-behavior"
    assert registry.read_text() == original
    # Rebuild without trial parameters in the same module, without cleaning generated sources.
    page.write_text(markup)
    run([*maven, "test"], TESTTR, success=False)
    restored = next(case for case in cases() if case.get("classname") == affected)
    assert "ELEMENT_MISSING" in ET.tostring(restored, encoding="unicode")
    registry.write_text(original.replace("#old", "#other"))
    assert "Registry veya" in run(trial, TESTTR, success=False)


if __name__ == "__main__":
    with TemporaryDirectory() as temporary:
        verify(Path(temporary).resolve())
    print("Locator trial acceptance passed")
