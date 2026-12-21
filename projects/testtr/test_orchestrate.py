import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import orchestrate as flow
from promote_locator import measured_policy
from workflow_metrics import summarize


class WorkflowTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.state = Path(tmp.name)
        self.module = flow.ROOT / "example-tests"
        self.policy = dict(allowedEvents=["pr", "requirement"], attempts=2, timeoutSeconds=90, modelBudget=0)
        self.event = dict(id="delivery", type="pr", revision=flow.git(self.module, "rev-parse", "HEAD").decode().strip())
        runner = patch.object(flow, "run_tests", side_effect=self.report)
        self.run_tests = runner.start()
        self.addCleanup(runner.stop)

    def execute(self):
        return flow.execute(self.module, self.state, self.policy.copy(), self.event.copy())

    def report(self, work, timeout):
        self.assertEqual(timeout, 90)
        self.assertTrue((work / "pom.xml").is_file())
        target = work / "target/surefire-reports"
        target.mkdir(parents=True)
        metadata = dict(scenarioId="Demo", requirement="REQ-GIRIS-001", requirementVersion="1",
                        requirementsSha256=flow.digest((work / "src/test/requirements.json").read_bytes()))
        (target / "TEST-demo.xml").write_text(
            '<testsuite><testcase classname="dev.testtr.generated.Demo"><system-out>TESTTR '
            + flow.encode(metadata).decode() + '</system-out></testcase></testsuite>')
        return 0

    def test_duplicate_and_conflict(self):
        original = self.execute()
        self.assertEqual(original["status"], "verified")
        self.assertEqual(self.execute(), original)
        self.event["revision"] = "different"
        self.assertEqual(self.execute()["reason"], "event-or-policy-conflict")
        self.run_tests.assert_called_once()

    def test_catalog_version(self):
        self.event.update(type="requirement", requirement="REQ-GIRIS-001", version="2")
        self.assertEqual(self.execute()["reason"], "requirement-conflict")
        self.run_tests.assert_not_called()
        self.event.update(id="next", version="1")
        self.assertEqual(self.execute()["status"], "verified")

    def test_no_permission(self):
        self.policy["allowedEvents"] = []
        self.assertEqual(self.execute()["reason"], "permission-denied")
        self.run_tests.assert_not_called()

    def test_timeout_limit(self):
        self.run_tests.side_effect = subprocess.TimeoutExpired("maven", 90)
        result = self.execute()
        self.assertEqual(result["reason"], "timeout")
        self.assertEqual(len(result["attempts"]), 2)

    def test_no_test_evidence(self):
        self.run_tests.side_effect = None
        self.run_tests.return_value = 0
        self.assertEqual(self.execute()["reason"], "no-scenario-evidence")

    def test_failed_build_is_not_retried(self):
        self.run_tests.side_effect = None
        self.run_tests.return_value = 1
        self.assertEqual(self.execute()["reason"], "build-or-test-failure")
        self.run_tests.assert_called_once()

    def test_live_owner_blocks_reentry(self):
        def concurrent(work, timeout):
            self.assertEqual(self.execute()["reason"], "active-owner")
            return self.report(work, timeout)
        self.run_tests.side_effect = concurrent
        self.assertEqual(self.execute()["status"], "verified")
        self.run_tests.assert_called_once()

    def test_resume_after_interruption(self):
        self.run_tests.side_effect = KeyboardInterrupt
        with self.assertRaises(KeyboardInterrupt):
            self.execute()
        self.run_tests.side_effect = self.report
        self.assertEqual(flow.resume(self.module.parent, self.state, self.policy), [])
        result, = flow.resume(self.module, self.state, self.policy)
        self.assertEqual(result["status"], "verified")
        self.assertEqual(flow.resume(self.module, self.state, self.policy), [])
        self.assertEqual([a["status"] for a in result["attempts"]], ["interrupted", "completed"])
        self.assertEqual(self.execute(), result)
        metrics = summarize(self.state, [])
        self.assertEqual((metrics["recoveries"], metrics["interrupted"]), (1, 1))

    def test_resume_respects_limit(self):
        self.policy["attempts"] = 1
        self.run_tests.side_effect = KeyboardInterrupt
        with self.assertRaises(KeyboardInterrupt):
            self.execute()
        self.assertEqual(self.execute()["reason"], "attempt-budget-exhausted")
        self.run_tests.assert_called_once()


class ExpansionTest(unittest.TestCase):
    def setUp(self):
        self.rules = dict(allowedObjects={"Demo": ["Other"]},
                          expansion=dict(eligibleObjects={"Demo": ["Save"]}, minimumRegistries=2))
        self.rows = [dict(page="Demo", name="Save", registryHash=h, decision="accepted",
                          assessment="correct", validation="passed", status="locator-change")
                     for h in ("v1", "v2")]

    def test_temporary_expansion(self):
        effective, added = measured_policy(self.rules, self.rows, "v3")
        self.assertEqual(effective["allowedObjects"]["Demo"], ["Other", "Save"])
        self.assertEqual(self.rules["allowedObjects"]["Demo"], ["Other"])
        self.assertEqual(added[0]["samples"], 2)

    def test_insufficient_or_unreliable_history(self):
        for changes in (dict(registryHash="v1"), dict(registryHash="v3"), dict(name="Other"),
                        dict(page="Other"), dict(decision="pending"), dict(assessment="incorrect"),
                        dict(validation="failed"), dict(decision="rejected")):
            with self.subTest(changes=changes):
                rows = [self.rows[0], dict(self.rows[1], **changes)]
                self.assertEqual(measured_policy(self.rules, rows, "v3")[1], [])
