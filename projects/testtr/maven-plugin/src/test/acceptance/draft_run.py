"""Run after installing the TestTR Maven goals, with Chrome installed. Makes no model calls."""
import json
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory

TESTTR = Path(__file__).resolve().parents[4]
sys.path.insert(0, str(TESTTR))
import draft_trial
from orchestrate import WRAPPER

MODULE = TESTTR / "example-tests"


def draft(name, *steps):
    lines = [f'Senaryo: "{name}".', '  Gereksinim: "REQ-GIRIS-001".', '  "Giriş" sayfası açılır.',
             *("  " + step for step in steps), "Senaryo sonu."]
    return {"requirement": "REQ-GIRIS-001", "version": "1", "rationale": name, "source": "\n".join(lines) + "\n"}


def run(args, code):
    result = subprocess.run(list(map(str, args)), cwd=TESTTR, stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, encoding="utf-8", errors="replace")
    assert result.returncode == code, result.stdout[-6000:]


def sources():
    return {p: p.read_bytes() for p in (MODULE / "src").rglob("*") if p.is_file()}


with TemporaryDirectory() as directory:
    directory = Path(directory)
    click = '"Giriş Yap" düğmesine tıklanır.'
    response = {"review": [], "drafts": [
        draft("Uyumlu", click, '"Mesaj" metni "Hoş geldiniz" olmalıdır.'),
        draft("Çelişen", click, '"Mesaj" metni "Güle güle" olmalıdır.'),
        draft("Tamamlanamayan", click, click),
        draft("Veri isteyen", '"Yetkili kullanıcı" verisi gereklidir ve "Ad" değişkenine alınır.',
              '"Kullanıcı Adı" alanına "Ad" değişkeninin değeri yazılır.',
              '"Kullanıcı Adı" alanının değeri "Ad" değişkeninin değeri olmalıdır.')]}
    (directory / "response.json").write_text(json.dumps(response), encoding="utf-8")
    before = sources()
    run([*WRAPPER, "-B", "-f", MODULE / "pom.xml", "dev.testtr:testtr-maven-plugin:0.1.0-SNAPSHOT:draft",
         f"-Dtesttr.aiResponse={directory / 'response.json'}", f"-Dtesttr.draftDirectory={directory / 'drafts'}"], 0)
    batch, = (directory / "drafts").iterdir()
    run([sys.executable, "-B", TESTTR / "run_drafts.py", MODULE, batch, "--maven-arg=-Pplaywright"], 1)
    report = json.loads((batch / "run-report.json").read_text(encoding="utf-8"))
    passed, mismatch, stuck, data = report["drafts"]
    assert [r["outcome"] for r in report["drafts"]] == ["passed", "ui-mismatch", "inconclusive", "passed"], report
    assert mismatch["line"] == 5 and "Güle güle" in mismatch["step"], mismatch
    assert "Hoş geldiniz" in mismatch["observation"] and "Hoş geldiniz" in mismatch["requirementText"], mismatch
    assert "Güle güle" in (batch / "run-report.md").read_text(encoding="utf-8")
    draft_trial.start(batch)
    trial = draft_trial.measure(batch.parent)
    assert (trial["origin"], trial["complete"], trial["pending"]) == ("response_file", False, 4), trial
    assert sources() == before, "Draft run changed module sources"
print("Draft execution, UI mismatch report and source isolation verified")
