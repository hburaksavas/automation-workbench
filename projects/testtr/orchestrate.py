"""Run a trusted TestTR revision once per project event. Python 3.10+."""
import argparse
import hashlib
import io
import json
import os
from pathlib import Path
import re
import signal
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parent
WRAPPER = [ROOT / "mvnw.cmd"] if os.name == "nt" else ["sh", ROOT / "mvnw"]


def digest(data):
    return hashlib.sha256(data).hexdigest()


def encode(value):
    return json.dumps(value, sort_keys=True, ensure_ascii=True).encode()


def save(path, job):
    temp = path.with_suffix(".tmp")
    temp.write_bytes(encode(job))
    temp.replace(path)


def git(module, *args):
    return subprocess.check_output(["git", *args], cwd=module)


def run_tests(module, timeout, options=("-Pplaywright",), goals=("clean", "test"), log=subprocess.DEVNULL):
    command = [*WRAPPER, "-B", "-f", module / "pom.xml", *options, *goals]
    with subprocess.Popen(command, cwd=ROOT, stdout=log,
                          stderr=subprocess.STDOUT, start_new_session=os.name != "nt") as process:
        try:
            return process.wait(timeout)
        except BaseException:
            if os.name == "nt":
                subprocess.run(["taskkill", "/PID", str(process.pid), "/T", "/F"],
                               stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            else:
                os.killpg(process.pid, signal.SIGKILL)
            raise


def evidence(module):
    cases = []
    for file in sorted((module / "target/surefire-reports").glob("TEST-*.xml")):
        for case in ET.parse(file).iter("testcase"):
            name = case.get("classname", "")
            metadata = [json.loads(line[7:]) for line in case.findtext("system-out", "").splitlines()
                        if line.startswith("TESTTR ")]
            row = {"class": name, "status": "passed"}
            for element in case:
                if element.tag in ("failure", "error", "skipped"):
                    row["status"] = element.tag
                    code = re.match(r"(?:(.+?\.testtr:\d+)\b)?.*\[TESTTR_DIAGNOSTIC:([A-Z_]+)]$",
                                    element.get("message", ""), re.S)
                    if code:
                        row.update(location=code[1], evidenceCode=code[2])
                if element.tag in ("flakyFailure", "flakyError", "rerunFailure", "rerunError"):
                    row["retryFailure"] = True
            if name.startswith("dev.testtr.generated."):
                if len(metadata) != 1 or name.split(".")[-1] != metadata[0].get("scenarioId"):
                    row["status"] = "missing-or-ambiguous-evidence"
                else:
                    for key in ("scenarioId", "requirement", "requirementVersion", "requirementsSha256"):
                        row[key] = metadata[0].get(key)
            cases.append(row)
    return cases


def check_event(policy, event, module):
    kind = event.get("type")
    expected = {"type", "id", "revision"}
    if kind == "requirement":
        expected.update(("requirement", "version"))
    if kind not in ("requirement", "pr") or set(event) != expected:
        return "unsupported-event"
    if any(not isinstance(v, str) or not v.strip() for v in event.values()):
        return "invalid-event"
    allowed = policy.get("allowedEvents")
    if not isinstance(allowed, list) or kind not in allowed:
        return "permission-denied"
    if any(type(policy.get(key)) != int or not low <= policy[key] <= high
           for key, low, high in (("attempts", 1, 3), ("timeoutSeconds", 1, 3600), ("modelBudget", 0, 0))):
        return "invalid-budget"
    if git(module, "rev-parse", "HEAD").decode().strip() != event["revision"]:
        return "revision-conflict"


def job_folder(module, state, event):
    identity = {"module": str(module), "id": event.get("id"), "type": event.get("type")}
    return state / digest(encode(identity))


def resume(module, state, policy):
    results = []
    for path in sorted(state.glob("*/job.json")):
        job = json.loads(path.read_bytes())
        if job["status"] == "running" and job_folder(module, state, job["event"]) == path.parent:
            results.append(execute(module, state, policy, job["event"]))
    return results


def execute(module, state, policy, event):
    folder = job_folder(module, state, event)
    folder.mkdir(parents=True, exist_ok=True)
    # Closing the descriptor releases ownership even after a process crash.
    with (folder / "owner.lock").open("a+b") as lock:
        lock.seek(0)
        try:
            if os.name == "nt":
                import msvcrt
                msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
            else:
                import fcntl
                fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except (BlockingIOError, PermissionError):
            return {"status": "running", "reason": "active-owner"}
        return execute_locked(module, folder, policy, event)


def execute_locked(module, folder, policy, event):
    path = folder / "job.json"
    job = {"event": event, "policyHash": digest(encode(policy)), "status": "running",
           "attempts": [], "modelCalls": 0, "modelCost": 0}

    def finish(reason):
        job.update(status="review" if reason else "verified", reason=reason)
        save(path, job)
        return job

    if path.exists():
        previous = json.loads(path.read_bytes())
        if previous["event"] != event or previous["policyHash"] != job["policyHash"]:
            conflict = folder / ("conflict-" + digest(encode(job)) + ".json")
            job.update(status="review", reason="event-or-policy-conflict")
            save(conflict, job)
            return job
        if previous["status"] != "running":
            return previous
        job = previous
        job["recoveries"] = job.get("recoveries", 0) + 1
        for attempt in job["attempts"]:
            if attempt["status"] == "running":
                attempt["status"] = "interrupted"

    save(path, job)
    try:
        reason = check_event(policy, event, module)
        if reason:
            return finish(reason)
        prefix = git(module, "rev-parse", "--show-prefix").decode().strip()
        tree = event["revision"] + ":" + prefix.rstrip("/")
        root = Path(git(module, "rev-parse", "--show-toplevel").decode().strip())
        archive = git(root, "archive", "--format=zip", tree, "--", "pom.xml", "src")
        job["sourceTree"] = git(module, "rev-parse", tree).decode().strip()
        if len(job["attempts"]) >= policy["attempts"]:
            return finish("attempt-budget-exhausted")
        for number in range(len(job["attempts"]), policy["attempts"]):
            with tempfile.TemporaryDirectory() as directory:
                work = Path(directory)
                with zipfile.ZipFile(io.BytesIO(archive)) as bundle:
                    bundle.extractall(work)
                if event["type"] == "requirement":
                    catalog = (work / "src/test/requirements.json").read_bytes()
                    job["catalogHash"] = digest(catalog)
                    matches = [r for r in json.loads(catalog)["requirements"]
                               if r["id"] == event["requirement"]]
                    if (len(matches) != 1 or matches[0]["version"] != event["version"]
                            or matches[0]["status"] != "approved"):
                        return finish("requirement-conflict")
                attempt = {"number": number + 1, "status": "running"}
                job["attempts"].append(attempt)
                save(path, job)
                start = time.monotonic()
                try:
                    code = run_tests(work, policy["timeoutSeconds"])
                except subprocess.TimeoutExpired:
                    attempt["status"] = "timeout"
                    continue
                finally:
                    attempt["seconds"] = round(time.monotonic() - start, 3)
                attempt.update(exitCode=code, status="completed")
                cases = evidence(work)
                attempt["cases"] = cases
                if code or any(c["status"] != "passed" or c.get("retryFailure") for c in cases):
                    return finish("build-or-test-failure")
                scenarios = [c for c in cases if c.get("scenarioId")]
                if not scenarios:
                    return finish("no-scenario-evidence")
                if event["type"] == "requirement" and not any(
                        c["requirement"] == event["requirement"] and c["requirementVersion"] == event["version"]
                        and c["requirementsSha256"] == job["catalogHash"] for c in scenarios):
                    return finish("no-matching-scenario")
                return finish(None)
        return finish("timeout")
    except (OSError, ValueError, TypeError, KeyError, ET.ParseError, zipfile.BadZipFile,
            subprocess.CalledProcessError) as error:
        job["error"] = type(error).__name__
        return finish("invalid-input-or-execution-error")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    for name in ("module", "state", "policy"):
        parser.add_argument(name, type=Path)
    parser.add_argument("event", type=Path, nargs="?")
    parser.add_argument("--resume", action="store_true")
    args = parser.parse_args()
    if args.resume == bool(args.event):
        parser.error("Supply either an event file or --resume")
    common = args.module.resolve(), args.state.resolve(), json.loads(args.policy.read_bytes())
    if args.resume:
        results = resume(*common)
        print(encode(results).decode())
        raise SystemExit(0 if all(r["status"] == "verified" for r in results) else 1)
    result = execute(*common, json.loads(args.event.read_bytes()))
    print(encode(result).decode())
    raise SystemExit(0 if result["status"] == "verified" else 1)
