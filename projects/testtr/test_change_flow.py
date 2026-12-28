import json
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import change_flow as change

ID = "Scenario_" + "a" * 64 + "Test"


class ChangeFlowTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.module = Path(tmp.name)
        self.write("src/test/registry/a.json", {"pages": {"A": {"objects": {"Kaydet": {}}}, "Boş": {"objects": {}}}})
        self.write("src/test/requirements.json", {"requirements": [
            {"id": "R-1", "version": "1", "status": "approved", "text": "Bağlı"},
            {"id": "R-2", "version": "1", "status": "approved", "text": "Açık"},
            {"id": "R-3", "version": "1", "status": "draft", "text": "Onaysız"}]})
        scenarios = self.module / "src/test/testtr"
        scenarios.mkdir()
        (scenarios / "a.testtr").write_text('Senaryo: "A".\n  Gereksinim: "R-1".\n', encoding="utf-8")
        self.impact = {"mode": "selected", "changedFiles": ["web/A.jsx"], "fallbackReasons": [], "coverageGaps": [],
                       "selected": [{"scenarioId": ID, "source": "a.testtr", "name": "A", "reasons": ["Neden"]}]}
        self.code, self.problem = 0, ""
        for target, options in (("run_tests", {"side_effect": self.maven}), ("git", {"return_value": b"base\n"})):
            patcher = patch.object(change.flow, target, **options)
            setattr(self, target, patcher.start())
            self.addCleanup(patcher.stop)

    def write(self, path, value):
        target = self.module / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(json.dumps(value), encoding="utf-8")

    def maven(self, module, timeout, options, goals, log):
        self.assertEqual(goals, ("clean", change.SELECT, "test"))
        self.assertIn("-Dtesttr.impactBase=base", options)
        if self.impact:
            Path(options[-1].split("=", 1)[1]).write_text(json.dumps(self.impact), encoding="utf-8")
        reports = module / "target/surefire-reports"
        reports.mkdir(parents=True, exist_ok=True)
        if self.problem is not None:
            (reports / "TEST-a.xml").write_text(
                f'<testsuite><testcase classname="dev.testtr.generated.{ID}">{self.problem}<system-out>TESTTR '
                + json.dumps({"scenarioId": ID}) + "</system-out></testcase></testsuite>", encoding="utf-8")
        return self.code

    def report(self):
        report = change.execute(self.module, "main", 90, [], None)
        self.assertIn("# Değişiklik koşum raporu", change.markdown(report))
        return report

    def test_selected_scenarios_pass(self):
        report = self.report()
        self.assertEqual((report["status"], report["reasons"]), ("verified", []))
        self.assertEqual(report["scenarios"][0]["outcome"], "passed")

    def test_failure_shows_location_and_code(self):
        self.code = 1
        self.problem = '<failure message="a.testtr:3 [Hata ayrıntıları gizlendi] [TESTTR_DIAGNOSTIC:ASSERTION_MISMATCH]"/>'
        report = self.report()
        self.assertEqual(report["reasons"], ["build-or-test-failure"])
        row = report["scenarios"][0]
        self.assertEqual((row["outcome"], row["location"], row["evidenceCode"]), ("failed", "a.testtr:3", "ASSERTION_MISMATCH"))

    def test_ignored_failure_and_missing_or_unstable_result_need_review(self):
        for problem, outcome in (("<failure/>", "failed"), ("<skipped/>", "failed"), ("<flakyFailure/>", "unstable")):
            self.problem = problem
            report = self.report()
            self.assertEqual((report["status"], report["scenarios"][0]["outcome"]), ("review", outcome))
        self.problem = None
        (self.module / "target/surefire-reports/TEST-a.xml").unlink()
        report = self.report()
        self.assertEqual((report["status"], report["scenarios"][0]["outcome"]), ("review", "not-run"))

    def test_gaps_name_the_missing_input(self):
        self.impact["coverageGaps"] = [{"page": page, "route": "/x", "files": ["web/X.jsx"]} for page in ("A", "Boş", None)]
        report = self.report()
        self.assertEqual(report["reasons"], ["coverage-gap"])
        self.assertEqual([g["nextStep"] for g in report["coverageGaps"]],
                         ["draft-ready", "add-registry-objects", "add-registry-page"])
        self.assertEqual([r["id"] for r in report["requirementsWithoutScenario"]], ["R-2"])
        (self.module / "src/test/requirements.json").unlink()
        self.assertEqual(self.report()["coverageGaps"][0]["nextStep"], "add-requirement")

    def test_shared_reasons_are_printed_once(self):
        self.impact.update(mode="all", fallbackReasons=["Ortak neden"])
        self.impact["selected"][0]["reasons"] = ["Ortak neden", "Özel neden"]
        text = change.markdown(self.report())
        self.assertEqual((text.count("Ortak neden"), text.count("Özel neden")), (1, 1))

    def test_nothing_selected(self):
        self.impact.update(mode="none", selected=[])
        self.assertEqual(self.report()["status"], "verified")
        self.impact["mode"] = "all"
        self.assertEqual(self.report()["reasons"], ["no-scenario"])

    def test_timeout_does_not_use_results(self):
        def killed(*args):
            self.maven(*args)
            raise subprocess.TimeoutExpired("maven", 90)
        self.run_tests.side_effect = killed
        report = self.report()
        self.assertEqual((report["reasons"], report["scenarios"][0]["outcome"]), (["timeout"], "not-run"))

    def test_missing_analysis_is_an_error(self):
        self.impact, self.code = None, 1
        self.assertRaises(ValueError, self.report)

    def test_invalid_base(self):
        self.assertRaises(ValueError, change.fork_point, self.module, "--all")
        self.git.side_effect = subprocess.CalledProcessError(128, "git")
        self.assertRaises(ValueError, change.fork_point, self.module, "missing")


if __name__ == "__main__":
    unittest.main()
