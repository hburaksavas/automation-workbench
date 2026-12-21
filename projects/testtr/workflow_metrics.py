"""Summarize local workflow records and optional Discovery review files."""
import json
from pathlib import Path
import sys

from promote_locator import discovery


def summarize(state, reviews):
    jobs = [json.loads(p.read_bytes()) for p in state.glob("*/job.json")]
    attempts = [a for j in jobs for a in j["attempts"]]
    builds = [a for a in attempts if "exitCode" in a]
    cases = [case for a in builds for case in a.get("cases", [])]
    result = {
        "jobs": len(jobs),
        "verified": sum(j["status"] == "verified" for j in jobs),
        "review": sum(j["status"] == "review" for j in jobs),
        "conflicts": len(list(state.glob("*/conflict-*.json"))),
        "timeouts": sum(a["status"] == "timeout" for a in attempts),
        "interrupted": sum(a["status"] == "interrupted" for a in attempts),
        "recoveries": sum(j.get("recoveries", 0) for j in jobs),
        "completedBuilds": len(builds),
        "buildSuccessRate": sum(a["exitCode"] == 0 for a in builds) / len(builds) if builds else None,
        "testcases": len(cases),
        "flakyPassed": sum(bool(c.get("retryFailure")) and c["status"] == "passed" for c in cases),
        "seconds": round(sum(a.get("seconds", 0) for a in attempts), 3),
        "modelCost": sum(j["modelCost"] for j in jobs),
        "locatorReviews": discovery("measure-locators", "--reviews", ",".join(reviews))["summary"] if reviews else None,
    }
    return result


if __name__ == "__main__":
    if len(sys.argv) < 2 or not Path(sys.argv[1]).is_dir():
        raise SystemExit("Usage: workflow_metrics.py STATE [REVIEW ...]")
    print(json.dumps(summarize(Path(sys.argv[1]), sys.argv[2:]), indent=2))
