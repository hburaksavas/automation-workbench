"""Run after installing the TestTR Maven goals and runner support, with Chrome installed. Makes no model calls."""
import json
from pathlib import Path
import shutil
import sys
from tempfile import TemporaryDirectory
import xml.etree.ElementTree as ET

TESTTR = Path(__file__).resolve().parents[4]
sys.path.insert(0, str(TESTTR))
import orchestrate as flow

HELPERS = """package dev.testtr;
import dev.testtr.runtime.ScenarioContext;
import java.nio.file.*;
import java.util.Map;
public final class RunHelpers {
    private static void log(String event, ScenarioContext context) {
        try { Files.writeString(Path.of("events.txt"), event + " " + context.runId() + " " + context.scopeId() + "\\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND); }
        catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
    }
    private static void fail(String event) { if (Files.exists(Path.of("fail-" + event))) throw new IllegalStateException("PRIVATE_VALUE"); }
    public static void environment(ScenarioContext context, Map<String, String> inputs) { log("environment", context); fail("environment"); }
    public static void removeEnvironment(ScenarioContext context, Map<String, String> inputs) { log("remove-environment", context); fail("cleanup"); }
    public static String user(ScenarioContext context, Map<String, String> inputs) { log("user", context); return "user-" + context.runId(); }
    public static void removeUser(ScenarioContext context, Map<String, String> inputs) { log("remove-user", context); }
}
"""


def write(path, text):
    target = module / path
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(text, encoding="utf-8")


def log_text():
    return (module / "maven.log").read_text(encoding="utf-8", errors="replace")[-6000:]


def reports():
    return [ET.parse(file) for file in (module / "target/surefire-reports").glob("TEST-*.xml")]


def failures():
    return [f.get("message").split(" ")[0] for report in reports() for kind in ("failure", "error") for f in report.iter(kind)]


def run():
    """Return the Maven exit code, helper events, data rows from JUnit reports and the run cleanup record."""
    (module / "events.txt").unlink(missing_ok=True)
    with (module / "maven.log").open("wb") as log:
        code = flow.run_tests(module, 240, ("-Pplaywright", "-Dtesttr.runScope=ci-42", "-Dtesttr.redactDiagnostics=true"), log=log)
    events = [line.split() for line in (module / "events.txt").read_text(encoding="utf-8").splitlines()]
    rows = [json.loads(line.split(" ", 1)[1]) for report in reports() for out in report.iter("system-out")
            for line in out.text.splitlines() if line.startswith("TESTTR_DATA ")]
    record, = (module / "target/testtr-run").glob("*.jsonl")
    for file in [record, *(module / "target/surefire-reports").iterdir()]:
        assert "PRIVATE_VALUE" not in file.read_text(encoding="utf-8"), file
    return code, events, rows, [json.loads(line) for line in record.read_text(encoding="utf-8").splitlines()]


with TemporaryDirectory(ignore_cleanup_errors=True) as directory:
    module = Path(directory).resolve()
    shutil.copy(TESTTR / "example-tests/pom.xml", module / "pom.xml")
    write("src/test/java/dev/testtr/RunHelpers.java", HELPERS)
    write("page.html", "<!doctype html><meta charset=utf-8><input id=ad>")
    write("src/test/registry.json", json.dumps({"pages": {"Sayfa": {"url": (module / "page.html").as_uri(),
          "objects": {"Ad": {"type": "input", "css": "#ad"}}}}}))
    operation = {"inputs": {}, "result": "void"}
    write("src/test/helpers.json", json.dumps({
        "Ortamı hazırla": {**operation, "method": "dev.testtr.RunHelpers.environment", "scope": "run",
                           "provides": {"Deneme ortamı": {}}, "cleanup": "Ortamı kaldır"},
        "Ortamı kaldır": {**operation, "method": "dev.testtr.RunHelpers.removeEnvironment"},
        "Kullanıcı aç": {**operation, "method": "dev.testtr.RunHelpers.user", "result": "text", "scope": "run",
                         "provides": {"Yetkili kullanıcı": {}}, "cleanup": "Kullanıcıyı sil"},
        "Kullanıcıyı sil": {**operation, "method": "dev.testtr.RunHelpers.removeUser"}}))
    for name in "AB":
        write(f"src/test/testtr/{name}.testtr", f'Senaryo: "{name}".\n  "Deneme ortamı" verisi gereklidir.\n'
              '  "Yetkili kullanıcı" verisi gereklidir ve "Kullanıcı" değişkenine alınır.\n  "Sayfa" sayfası açılır.\n'
              '  "Ad" alanına "Kullanıcı" değişkeninin değeri yazılır.\n'
              '  "Ad" alanının değeri "Kullanıcı" değişkeninin değeri olmalıdır.\nSenaryo sonu.\n')

    code, events, rows, cleanups = run()
    assert code == 0, log_text()
    assert [e[0] for e in events] == ["environment", "user", "remove-user", "remove-environment"], events
    assert len({e[1] for e in events}) == 1 and {e[2] for e in events} == {"ci-42"}, events
    # Both JUnit reports name the shared data; the cleanup outcome is recorded once, in reverse order.
    assert sorted(r["data"] for r in rows) == ["Deneme ortamı"] * 2 + ["Yetkili kullanıcı"] * 2, rows
    assert {(r["runId"], r["scope"], r["preparation"]) for r in rows} == {(events[0][1], "run", "passed")}, rows
    assert [(r["data"], r["cleanup"]) for r in cleanups] == [("Yetkili kullanıcı", "passed"), ("Deneme ortamı", "passed")], cleanups
    first = events[0][1]

    (module / "fail-cleanup").touch()
    code, events, rows, cleanups = run()
    assert code == 1 and events[0][1] != first, events
    assert [(r["data"], r["cleanup"]) for r in cleanups] == [("Yetkili kullanıcı", "passed"), ("Deneme ortamı", "failed")], cleanups
    # The failure names the scenario that asked first; Surefire does not fix the class order on every system.
    assert failures() in (["A.testtr:2"], ["B.testtr:2"]), failures()
    (module / "fail-cleanup").unlink()

    # A failed preparation is not repeated: both scenarios fail and the partial data is still cleaned.
    (module / "fail-environment").touch()
    code, events, rows, cleanups = run()
    assert code == 1 and [e[0] for e in events] == ["environment", "remove-environment"], events
    assert [(r["preparation"], r["cleanup"]) for r in cleanups] == [("failed", "passed")], cleanups
    assert sorted(failures()) == ["A.testtr:2", "B.testtr:2"], failures()
print("Run data prepared once, shared, cleaned and reported in real Maven runs")
