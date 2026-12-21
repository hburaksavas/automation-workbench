"""Run from a checkout with the TestTR goals installed and Chrome available."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET

HERE = Path(__file__).resolve().parent
MVN = HERE.parent / ("mvnw.cmd" if os.name == "nt" else "mvnw")


def check(root, label, expected, *options, broken=False):
    command = [MVN, "-f", root / "pom.xml", *options, "test"]
    result = subprocess.run(command, cwd=HERE.parent, stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, timeout=240)
    log = result.stdout.decode("utf-8", errors="replace")
    if (result.returncode != 0) != broken:
        raise AssertionError(log[-4000:])
    folder = root / ("target/testtr" if "-Ptesttr" in options else "target")
    cases = [case for path in (folder / "surefire-reports").glob("TEST-*.xml")
             for case in ET.parse(path).iter("testcase")]
    actual = []
    for case in cases:
        name = "pilot" if case.get("classname").startswith("dev.testtr.generated.") else case.get("name")
        status = next((tag for tag in ("error", "failure", "skipped") if case.find(tag) is not None), "passed")
        actual.append((name, status))
    assert sorted(actual) == sorted(expected.items()), actual
    assert log.count("ACCOUNT_LOGIN") == log.count("ACCOUNT_CLOSED") == 1, log[-2500:]
    if broken:
        assert "bakiye.testtr:4" in ET.tostring(cases[0], encoding="unicode")
    print(label, actual, flush=True)


def verify(root):
    shutil.copytree(HERE / "src", root / "src")
    shutil.copyfile(HERE / "pom.xml", root / "pom.xml")
    original = {"Belly - a few cukes": "skipped", "currency": "passed",
                "Customer area - Open balance": "passed", "Customer area - Existing help": "passed"}
    check(root, "default", original, "clean")
    check(root, "combined", {**original, "Customer area - Open balance": "skipped",
                            "pilot": "passed"}, "-Ptesttr", "clean")
    check(root, "rollback without clean", original)
    only = ["-Ptesttr", "-Dtest=Scenario_*Test", "clean"]
    check(root, "pilot", {"pilot": "passed"}, *only)
    page = root / "src/test/resources/account.html"
    page.write_bytes(page.read_bytes().replace(b"120 TL", b"119 TL"))
    check(root, "source diagnostic", {"pilot": "failure"}, *only, broken=True)


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as folder:
        verify(Path(folder).resolve())
