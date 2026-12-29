import json
import tempfile
import unittest
from pathlib import Path

import draft_trial as trial


class DraftTrialTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)

    def write(self, path, value):
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(value), encoding="utf-8")

    def batch(self, name="a", **changes):
        batch = self.root / name
        rows = [{"draft": f"draft-{n}.testtr", "requirement": "R-1", "outcome": o}
                for n, o in ((1, "passed"), (2, "ui-mismatch"))]
        self.write(batch / "manifest.json", {"origin": "openai", "requestedModel": "m", "attempts": 1, "drafts": rows,
                                             "requirementsSha256": "r", "registrySha256": "g",
                                             "compilerVersion": "1", **changes})
        self.write(batch / "run-report.json", {"drafts": rows, "review": [{"requirement": "R-2", "reason": "Belirsiz"}],
                                               "approvedRequirements": ["R-1", "R-2", "R-3"]})
        return batch

    def decide(self, batch):
        form = trial.read(trial.start(batch))
        form["drafts"][0]["decision"] = "accepted"
        form["drafts"][1].update(decision="rejected", issue="invented-rule")
        form["questions"][0]["decision"] = "accepted"
        # R-3 was ignored by the model and must still count against coverage.
        for row, missing in zip(form["coverage"], (1, 0, 2), strict=True):
            row["missingCases"] = missing
        self.write(batch / "review.json", form)
        return form

    def test_measure(self):
        self.decide(self.batch())
        result = trial.measure(self.root)
        self.assertTrue(result["complete"])
        self.assertEqual((result["acceptanceRate"], result["coverageRate"], result["usefulQuestionRate"]), (0.5, 0.25, 1))
        self.assertEqual(result["issues"], {"invented-rule": 1})

    def test_unfinished_work_stays_visible(self):
        self.decide(self.batch())
        self.batch("b", attempts=2)
        (self.root / "c").mkdir()
        result = trial.measure(self.root)
        self.assertFalse(result["complete"])
        self.assertIsNone(result["coverageRate"])
        self.assertEqual((result["failedGenerations"], result["unreviewedBatches"], result["pending"]), (1, 1, 2))
        self.assertEqual(result["validOnFirstAttempt"], 1)

    def test_only_failed_generations(self):
        (self.root / "c").mkdir()
        self.assertEqual(trial.measure(self.root)["failedGenerations"], 1)

    def test_recorded_and_live_batches_are_not_mixed(self):
        self.batch()
        self.batch("b", origin="response_file")
        self.assertRaises(ValueError, trial.measure, self.root)

    def test_invalid_or_stale_reviews(self):
        batch = self.batch()
        original = self.decide(batch)
        self.assertRaises(FileExistsError, trial.start, batch)
        for change in ({"issue": None}, {"decision": "yes"}, {"outcome": "passed"}):
            form = json.loads(json.dumps(original))
            form["drafts"][1].update(change)
            self.write(batch / "review.json", form)
            self.assertRaises(ValueError, trial.measure, self.root)
        self.write(batch / "review.json", original)
        report = trial.read(batch / "run-report.json")
        self.write(batch / "run-report.json", {**report, "changed": True})
        self.assertRaises(ValueError, trial.measure, self.root)

    def test_check(self):
        source = self.root / "src/test"
        template = trial.read(trial.Path(trial.__file__).parent / "canli-deneme/gereksinim-sablonu.json")
        self.write(source / "registry/a.json", {})
        self.write(source / "requirements.json", template)
        self.assertRaisesRegex(ValueError, "No approved", trial.check, self.root)
        template["requirements"][0]["status"] = "approved"
        self.write(source / "requirements.json", template)
        self.assertRaisesRegex(ValueError, "placeholders", trial.check, self.root)
        template["requirements"][0].update(id="R-1", text="Mesaj görünür.")
        self.write(source / "requirements.json", template)
        self.write(source / "helpers.json", {"Aç": {"provides": {"Kullanıcı": {}}, "valueDescription": "Ad"}, "Sil": {}})
        self.assertEqual(trial.check(self.root),
                         {"approvedRequirements": ["R-1"], "dataNeeds": {"Kullanıcı": "Ad"}, "files": ["src/test/registry/a.json"]})


if __name__ == "__main__":
    unittest.main()
