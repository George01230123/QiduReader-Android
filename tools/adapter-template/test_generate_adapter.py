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

    def test_rejects_malformed_local_and_injectable_hosts(self):
        for url in ("https://[::1]", "https://sub.localhost", "https://router.local",
                    "https://a.internal", "https://foo..example.org", "https://-bad.example.org",
                    "https://example.org\\evil", "https://exa\nmple.org", "https://example.org\"evil",
                    "https://example.org/\n", "https://example.org/#token", "https://example.org/?token=secret"):
            with self.subTest(url=url), self.assertRaises(ValueError): parse_site(url)

    def test_generated_contracts_are_executable_and_use_only_injected_pages(self):
        parsed, base = parse_site("https://novel.example.org/")
        with tempfile.TemporaryDirectory() as tmp:
            out=Path(tmp); cls=write(out,parsed,base,"示例","综合小说")
            java=(out/(cls+".java")).read_text(encoding="utf-8")
            test=(out/(cls+"Test.java")).read_text(encoding="utf-8")
            self.assertIn("Source.PageReader pages",java)
            self.assertNotIn("@Ignore",test);self.assertNotIn("assertTrue(true)",test)
            for operation in ("adapter.search(","adapter.details(","adapter.catalog(","adapter.chapter("):
                self.assertIn(operation,test)
            self.assertIn("Unexpected fixture request",test)
            folder=out/"resources"/"adapters"/parsed.hostname
            fixture=json.loads((folder/"fixture-source.json").read_text(encoding="utf-8"))
            pages=json.loads((folder/"fixture-pages.json").read_text(encoding="utf-8"))
            self.assertEqual("https://novel.example.org",fixture["bookSourceUrl"])
            self.assertIn("/chapter/1_2",pages)
            self.assertIn("/json",pages)

if __name__ == "__main__": unittest.main()
