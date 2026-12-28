"""Run after installing the TestTR Maven goals, with Chrome installed. Makes no model calls."""
import json
from pathlib import Path
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory

TESTTR = Path(__file__).resolve().parents[4]


def write(path, text):
    target = repo / path
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(text, encoding="utf-8")


def git(*args):
    subprocess.run(["git", "-c", "user.name=TestTR", "-c", "user.email=testtr@example.invalid", "-c", "commit.gpgsign=false",
                    *args], cwd=repo, check=True, stdout=subprocess.DEVNULL)


def app(*pages):
    routes = "".join(f'<Route path="/{page}.html" element={{<{page} />}} />' for page in pages)
    write("web/App.jsx", "".join(f"import {page} from './{page}';\n" for page in pages)
          + f"export default <Routes>{routes}</Routes>;\n")


def scenario(page, expected):
    write(f"tests/src/test/testtr/{page}.testtr", f'Senaryo: "{page} testi".\n  Gereksinim: "REQ-{page}".\n'
          f'  "{page}" sayfası açılır.\n  "Mesaj" metni "{expected}" olmalıdır.\nSenaryo sonu.\n')


def check(code):
    result = subprocess.run([sys.executable, "-B", str(TESTTR / "change_flow.py"), str(repo / "tests"), "--base", "main",
                             "--timeout", "240", "--maven-arg=-Pplaywright"],
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, encoding="utf-8", errors="replace")
    output = repo / "tests/target/testtr-change.json"
    log = output.with_suffix(".log")
    assert result.returncode == code, result.stdout + (log.read_text(encoding="utf-8", errors="replace")[-6000:] if log.exists() else "")
    report = json.loads(output.read_text(encoding="utf-8"))
    assert output.with_suffix(".md").is_file() and log.stat().st_size
    return report, {s["name"]: s["outcome"] for s in report["scenarios"]}


with TemporaryDirectory(ignore_cleanup_errors=True) as directory:
    repo = Path(directory).resolve()
    (repo / "tests").mkdir()
    shutil.copy(TESTTR / "example-tests/pom.xml", repo / "tests/pom.xml")
    write(".gitignore", "target/\n")
    site = (repo / "site").as_uri()
    pages = {}
    for page in "ABC":
        write(f"site/{page}.html", f"<!doctype html><meta charset=utf-8><p id=mesaj>Merhaba {page}</p>")
        write(f"web/{page}.jsx", f"export default () => <p id=\"mesaj\">Merhaba {page}</p>;\n")
        pages[page] = {"url": f"{site}/{page}.html", "objects": {"Mesaj": {"type": "text", "css": "#mesaj"}}}
    app("A", "B")
    write("tests/src/test/registry/pages.json", json.dumps({"pages": pages}))
    write("tests/src/test/requirements.json", json.dumps({"schemaVersion": 1, "requirements": [
        {"id": f"REQ-{page}", "version": "1", "status": "approved", "text": f"{page} sayfasında Merhaba {page} görünür."}
        for page in "ABC"]}))
    write("tests/src/test/impact.json", json.dumps({"schemaVersion": 1, "pages": {}, "imports": {"roots": ["web"]},
          "routes": {"files": ["web/App.jsx"], "basename": site.removeprefix("file://")}}))
    scenario("A", "Merhaba A")
    scenario("B", "Merhaba B")
    git("init", "-q", "-b", "main")
    git("add", ".")
    git("commit", "-q", "-m", "base")
    git("switch", "-q", "-c", "change")

    write("web/B.jsx", "export default () => <p id=\"mesaj\">Merhaba B!</p>;\n")
    report, outcomes = check(0)
    assert outcomes == {"B testi": "passed"} and report["status"] == "verified", report

    # The change branch adds a page without a scenario and a route that the Registry does not know.
    write("web/D.jsx", "export default () => null;\n")
    app("A", "B", "C", "D")
    git("add", ".")
    git("commit", "-q", "-m", "change")
    report, outcomes = check(1)
    # Nothing tests D, so the documented fallback runs every scenario.
    assert outcomes == {"A testi": "passed", "B testi": "passed"} and report["selection"] == "all", report
    assert report["reasons"] == ["coverage-gap"], report
    assert {(g["page"], g["nextStep"]) for g in report["coverageGaps"]} == {("C", "draft-ready"), (None, "add-registry-page")}, report
    assert [r["id"] for r in report["requirementsWithoutScenario"]] == ["REQ-C"], report

    scenario("B", "Güle güle")
    report, outcomes = check(1)
    row, = [s for s in report["scenarios"] if s["name"] == "B testi"]
    assert outcomes["A testi"] == "passed", report
    assert report["reasons"] == ["build-or-test-failure", "coverage-gap"], report
    assert (row["outcome"], row["location"], row["evidenceCode"]) == ("failed", "B.testtr:4", "ASSERTION_MISMATCH"), report
print("Impacted scenarios, coverage gaps and failure reporting verified in one command")
