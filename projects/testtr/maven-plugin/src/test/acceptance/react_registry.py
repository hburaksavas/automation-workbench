"""Takes React source candidates through Discovery's proposal, browser validation and snapshot steps."""
import json
import os
import shutil
import subprocess
import tempfile
from pathlib import Path

root = Path(__file__).resolve().parents[4]
jar = root.parent / "testtr-discovery/target/testtr-discovery-0.1.0-SNAPSHOT.jar"
wrapper = [str(root / "mvnw.cmd")] if os.name == "nt" else ["sh", str(root / "mvnw")]


def run(*command):
    subprocess.run([str(part) for part in command], cwd=module, check=True, timeout=240)


def write(path, text):
    target = module / path
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(text, encoding="utf-8")


with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as directory:
    module = Path(directory).resolve()
    shutil.copy(root / "example-tests/pom.xml", module / "pom.xml")
    site = (module / "site").as_uri()
    # The page is the HTML that this component renders; no React build is needed here.
    write("web/App.jsx", "import Page from './Page';\nexport default <Route path=\"/page.html\" element={<Page />} />;\n")
    write("web/Page.jsx", """export default () => <>
  <p>Müşteri'nin kaydı</p>
  <label htmlFor="no">Müşteri No</label><input id="no" />
  <button data-testid="kaydet">Kaydet</button>
  {rows.map(row => <button key={row} id="satir">Satır</button>)}
  <button id="dil">{t('language')}</button>
</>;
""")
    write("site/page.html", "<!doctype html><meta charset=utf-8><p>Müşteri'nin kaydı</p><label for=no>Müşteri No</label><input id=no>"
          "<button data-testid=kaydet>Kaydet</button><button id=satir>Satır</button><button id=satir>Satır</button><button id=dil>Dil</button>")
    write("src/test/registry/p.json", json.dumps({"pages": {"Müşteri": {"url": site + "/page.html", "objects": {
        "Kaydet": {"type": "button", "css": "#eski"}}}}}, ensure_ascii=False))
    write("src/test/impact.json", json.dumps({"schemaVersion": 1, "pages": {}, "imports": {"roots": ["web"]}, "routes": {
        "files": ["web/App.jsx"], "basename": site.removeprefix("file://")}}))
    original = (module / "src/test/registry/p.json").read_bytes()
    run("git", "init", "-q")
    run(*wrapper, "-q", "-B", "dev.testtr:testtr-maven-plugin:0.1.0-SNAPSHOT:react-registry")
    report = json.loads((module / "target/testtr-react-registry.json").read_text(encoding="utf-8"))
    assert [item["element"] for item in report["skipped"]] == ["button"], report
    assert not report["uncertainties"], report
    run("java", "-jar", jar, "suggest-registry", "--discovery", "target/testtr-react-registry.json",
        "--registry", "src/test/registry", "--output", "target/proposal.json")
    run("java", "-jar", jar, "validate-registry", "--proposal", "target/proposal.json", "--output", "target/validated.json")
    candidates = {item["name"]: item for item in json.loads((module / "target/validated.json").read_text(encoding="utf-8"))["candidates"]}
    assert {name: (item["changeKind"], item["validation"]) for name, item in candidates.items()} == {
        "Müşteri No": ("new", "passed"), "Kaydet": ("locator-change", "passed"), "Satır": ("new", "failed")}, candidates
    accepted = ",".join(candidates[name]["id"] for name in ("Müşteri No", "Kaydet"))
    run("java", "-jar", jar, "apply-registry", "--proposal", "target/validated.json", "--registry", "src/test/registry",
        "--accept", accepted, "--output", "target/next.json")
    objects = json.loads((module / "target/next.json").read_text(encoding="utf-8"))["pages"]["Müşteri"]["objects"]
    assert objects == {"Kaydet": {"type": "button", "css": '[data-testid="kaydet"]'},
                       "Müşteri No": {"type": "input", "css": '[id="no"]'}}, objects
    assert (module / "src/test/registry/p.json").read_bytes() == original
print("React source candidates, browser validation and Registry snapshot verified")
