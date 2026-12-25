import json, tempfile, unittest
from pathlib import Path
from generate_adapter import parse_site, write

class GeneratorTest(unittest.TestCase):
    def test_rejects_http_ip_credentials_and_nonstandard_port(self):
        for url in ("http://example.com", "https://127.0.0.1", "https://u:p@example.com", "https://example.com:8443"):
            with self.assertRaises(ValueError): parse_site(url)

    def test_generates_disabled_unverified_contract(self):
        parsed, base = parse_site("https://novel.example.org/")
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp); cls = write(out, parsed, base, "示例小说站", "玄幻奇幻")
            config = json.loads((out / "adapter-config.json").read_text(encoding="utf-8"))
            self.assertEqual("Novel_example_orgAdapter", cls)
            self.assertFalse(config["enabled"]); self.assertFalse(config["verified"])
            self.assertEqual("pending", config["tests"]["chapter"])
            self.assertTrue((out / (cls + ".java")).exists())
            self.assertTrue((out / (cls + "Test.java")).exists())

if __name__ == "__main__": unittest.main()
