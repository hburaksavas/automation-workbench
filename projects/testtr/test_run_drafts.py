import json
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
from xml.sax.saxutils import quoteattr

import run_drafts as drafts

SOURCE = 'Senaryo: "Mesaj".\n  Gereksinim: "R-1".\n  "Mesaj" metni "Merhaba" olmalıdır.\nSenaryo sonu.\n'


class RunDraftsTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.module, self.batch = Path(tmp.name) / "module", Path(tmp.name) / "batch"
        scenarios = self.module / "src/test/testtr"
        scenarios.mkdir(parents=True)
        self.batch.mkdir()
        (self.module / "pom.xml").write_text("<project/>")
        (scenarios / "existing.testtr").write_text("existing")
        catalog = json.dumps({"requirements": [{"id": "R-1", "version": "1", "status": "approved", "text": "Merhaba görünür."}]}).encode()
        (self.module / "src/test/requirements.json").write_bytes(catalog)
        self.manifest = {"requirementsSha256": drafts.flow.digest(catalog), "registrySha256": "registry", "review": [],
                         "drafts": [{"requirement": "R-1", "version": "1", "source": SOURCE, "rationale": "Kapsam"}]}
        (self.batch / "manifest.json").write_text(json.dumps(self.manifest), encoding="utf-8")
        (self.batch / "draft-1.testtr").write_text(SOURCE, encoding="utf-8", newline="\n")
        self.metadata = {"source": "draft-1.testtr", "requirement": "R-1", "requirementVersion": "1",
                         "registrySha256": "registry"}
        self.problem = ""
        runner = patch.object(drafts.flow, "run_tests", side_effect=self.report)
        self.run_tests = runner.start()
        self.addCleanup(runner.stop)

    def report(self, work, timeout, options):
        self.assertEqual([p.name for p in (work / "src/test/testtr").iterdir()], ["draft-1.testtr"])
        self.assertIn("-Dtest=Scenario_*Test", options)
        target = work / "target/surefire-reports"
        target.mkdir(parents=True)
        (target / "TEST-a.xml").write_text(
            f"<testsuite><testcase>{self.problem}<system-out>TESTTR {json.dumps(self.metadata)}"
            "</system-out></testcase></testsuite>", encoding="utf-8")
        return 1 if self.problem else 0

    def row(self):
        report = drafts.execute(self.module, self.batch, 90, [])
        self.assertIn("draft-1.testtr", drafts.markdown(report))
        return report["drafts"][0]

    def failure(self, code):
        message = quoteattr(f"draft-1.testtr:3 [TESTTR_DIAGNOSTIC:{code}]")
        self.problem = (f"<failure message={message}>x\nCaused by: dev.testtr.runtime.UiFailure: "
                        "text beklenen=Merhaba; gözlenen={text=Selam}\n\tat x</failure>")

    def test_changed_data_operations_stop_only_drafts_that_use_them(self):
        helpers = self.module / "src/test/helpers.json"
        helpers.write_text("{}")
        self.manifest["helpersSha256"] = "before"
        (self.batch / "manifest.json").write_text(json.dumps(self.manifest), encoding="utf-8")
        self.assertEqual(self.row()["outcome"], "passed")
        source = SOURCE.replace('  "Mesaj"', '  "Müşteri" verisi gereklidir.\n  "Mesaj"')
        self.manifest["drafts"][0]["source"] = source
        (self.batch / "draft-1.testtr").write_text(source, encoding="utf-8", newline="\n")
        (self.batch / "manifest.json").write_text(json.dumps(self.manifest), encoding="utf-8")
        self.assertRaisesRegex(ValueError, "Data preparation", self.row)
        self.manifest["helpersSha256"] = drafts.flow.digest(helpers.read_bytes())
        (self.batch / "manifest.json").write_text(json.dumps(self.manifest), encoding="utf-8")
        self.assertEqual(self.row()["outcome"], "passed")

    def test_passed(self):
        self.assertEqual(self.row()["outcome"], "passed")
        self.assertTrue((self.module / "src/test/testtr/existing.testtr").is_file())

    def test_mismatch_shows_requirement_step_and_observation(self):
        self.failure("ASSERTION_MISMATCH")
        row = self.row()
        self.assertEqual(row["outcome"], "ui-mismatch")
        self.assertEqual(row["step"], '"Mesaj" metni "Merhaba" olmalıdır.')
        self.assertEqual(row["requirementText"], "Merhaba görünür.")
        self.assertIn("Selam", row["observation"])

    def test_other_failures_are_not_reported_as_mismatch(self):
        for code in ("ELEMENT_MISSING", "ACTION_NOT_READY"):
            self.failure(code)
            self.assertEqual(self.row()["outcome"], "inconclusive")
        for problem in ("<error/>", "<skipped/>", "<flakyFailure/>"):
            self.problem = problem
            self.assertEqual(self.row()["outcome"], "inconclusive")

    def test_missing_or_foreign_evidence(self):
        self.metadata["requirementVersion"] = "2"
        self.assertEqual(self.row()["outcome"], "not-run")
        self.metadata["registrySha256"] = "changed"
        self.assertEqual(self.row()["outcome"], "stale-registry")
        self.run_tests.side_effect = None
        self.run_tests.return_value = 1
        self.assertEqual(self.row()["outcome"], "not-run")

    def test_timeout(self):
        self.run_tests.side_effect = subprocess.TimeoutExpired("maven", 90)
        self.assertEqual(self.row()["outcome"], "not-run")

    def test_questions_only(self):
        self.manifest.update(drafts=[], review=[{"requirement": "R-1", "reason": "Belirsiz"}])
        (self.batch / "manifest.json").write_text(json.dumps(self.manifest), encoding="utf-8")
        report = drafts.execute(self.module, self.batch, 90, [])
        self.assertEqual((report["drafts"], report["timedOut"]), ([], False))
        self.assertEqual(report["approvedRequirements"], ["R-1"])
        self.assertIn("Belirsiz", drafts.markdown(report))
        self.run_tests.assert_not_called()

    def test_changed_inputs_are_rejected_before_running(self):
        (self.batch / "draft-1.testtr").write_text("edited")
        self.assertRaises(ValueError, self.row)
        (self.module / "src/test/requirements.json").write_text("{}")
        self.assertRaises(ValueError, self.row)
        self.run_tests.assert_not_called()


if __name__ == "__main__":
    unittest.main()
