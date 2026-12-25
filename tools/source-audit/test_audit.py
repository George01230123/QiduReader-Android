import importlib.util
import pathlib
import unittest

spec = importlib.util.spec_from_file_location('audit', pathlib.Path(__file__).with_name('audit.py'))
audit = importlib.util.module_from_spec(spec)
spec.loader.exec_module(audit)

class AuditTest(unittest.TestCase):
    def test_ip_guard_rejects_reserved_and_embedded_private(self):
        for ip in ['198.18.0.10', '127.0.0.1', '10.0.0.2', '169.254.1.2', '::1', 'ff02::1', '64:ff9b::a00:1']:
            self.assertFalse(audit.public_ip(ip), ip)
        for ip in ['8.8.8.8', '2606:4700::1111']:
            self.assertTrue(audit.public_ip(ip), ip)

    def test_inventory_keeps_rule_identity_and_provenance(self):
        source = {'bookSourceName': '女频测试', 'bookSourceUrl': 'https://example.org/', 'ruleSearch': {'name': '.name@text'}}
        first = audit.inspect_source(source, 'repo1', '2026-12-23T00:00:00Z')
        second = audit.inspect_source(source, 'repo2', '2026-12-23T00:00:00Z')
        self.assertEqual(first['rule_sha256'], second['rule_sha256'])
        self.assertEqual('example.org', first['host'])
        self.assertEqual('female', first['audience'])
        self.assertEqual('untested', first['live_status'])
        self.assertEqual('repo1', first['repository'])

    def test_duplicates_distinguish_site_and_rule(self):
        rows = [{'host': 'a.org', 'rule_sha256': 'x'}, {'host': 'a.org', 'rule_sha256': 'y'}, {'host': 'b.org', 'rule_sha256': 'x'}]
        self.assertEqual({'entries': 3, 'unique_sites': 2, 'unique_rules': 2, 'duplicate_rules': 1}, audit.summary(rows))

    def test_url_policy(self):
        for url in ['http://example.org/', 'https://user:password@example.org/', 'https://example.org:8443/', 'file:///a', 'https://127.0.0.1/']:
            with self.assertRaises(ValueError): audit.checked_url(url)
        self.assertEqual('example.org', audit.checked_url('https://example.org/').hostname)

    def test_bad_repo_is_not_success(self):
        for body in [b'<html>login</html>', b'{broken', b'[]', b'null']:
            with self.assertRaises(ValueError): audit.parse_repository(body)
        self.assertEqual(1, len(audit.parse_repository(b'[{"bookSourceName":"A","bookSourceUrl":"https://example.org"}]')))

    def test_rule_hash_ignores_transient_metadata_but_not_parser(self):
        first = {'bookSourceUrl': 'https://example.org', 'bookSourceName': 'A', 'lastUpdateTime': 1, 'ruleContent': {'content': '#body@text'}}
        second = dict(first, lastUpdateTime=2)
        self.assertEqual(audit.inspect_source(first, 'repo', 'time')['rule_sha256'], audit.inspect_source(second, 'repo', 'time')['rule_sha256'])
        second['ruleContent'] = {'content': '#other@text'}
        self.assertNotEqual(audit.inspect_source(first, 'repo', 'time')['rule_sha256'], audit.inspect_source(second, 'repo', 'time')['rule_sha256'])

if __name__ == '__main__': unittest.main()
