"""Bounded, read-only Legado repository inventory. Never enables an untested source.

Uses only Python's standard library. Direct HTTPS connections pin a vetted DNS
answer while retaining the original hostname for SNI and certificate validation.
"""
import argparse
import concurrent.futures
import datetime
import hashlib
import http.client
import ipaddress
import json
import pathlib
import socket
import ssl
import time
import threading
import queue
import urllib.parse

REPOSITORIES = [
    'https://legado.aoaostar.com/sources/b778fe6b.json',
    'https://legado.aoaostar.com/sources/71e56d4f.json',
    'https://cdn.jsdelivr.net/gh/tickmao/Novel@master/sources/legado/full.json',
    'https://cdn.jsdelivr.net/gh/tickmao/Novel@master/sources/legado/full-extended.json',
    'https://namofree.gitee.io/yuedu3/legado3_booksource_by_Namo.json',
    'https://e-c.coding.net/p/yicheng/d/YD/git/raw/master/sy.json',
    'https://tangguochaotian.coding.net/p/tangguoshuyuan1015/d/tangguo/git/raw/master/exportBookSource.json',
    'https://guaner001125.coding.net/p/coding-code-guide/d/booksources/git/raw/master/sources/guaner.json',
]
MAX_BYTES = 32 * 1024 * 1024

def public_ip(raw):
    ip = ipaddress.ip_address(raw)
    if isinstance(ip, ipaddress.IPv6Address):
        if ip.ipv4_mapped: return public_ip(str(ip.ipv4_mapped))
        if ip in ipaddress.ip_network('64:ff9b::/96'): return public_ip(str(ipaddress.IPv4Address(int(ip) & 0xffffffff)))
        if ip.sixtofour or ip.teredo: return False
    return ip.is_global and not ip.is_multicast and not ip.is_reserved

def checked_url(raw):
    u = urllib.parse.urlsplit(raw)
    if u.scheme != 'https' or not u.hostname or u.username or u.password or u.port not in (None, 443) or '\\' in raw:
        raise ValueError('URL requires HTTPS:443 without credentials')
    try: ipaddress.ip_address(u.hostname)
    except ValueError: pass
    else: raise ValueError('Literal IP URL is not allowed')
    if u.hostname.endswith(('.local', '.localhost', '.invalid')) or '.' not in u.hostname:
        raise ValueError('Non-public hostname')
    return u

class PinnedHTTPS(http.client.HTTPSConnection):
    def __init__(self, hostname, ip):
        super().__init__(hostname, timeout=5, context=ssl.create_default_context())
        self.ip = ip
    def connect(self):
        raw = socket.create_connection((self.ip, 443), self.timeout)
        try: self.sock = self._context.wrap_socket(raw, server_hostname=self.host)
        except BaseException: raw.close(); raise

def resolve(host):
    result = queue.Queue(maxsize=1)
    def query():
        try: result.put((True, socket.getaddrinfo(host, 443, type=socket.SOCK_STREAM)))
        except Exception as exc: result.put((False, exc))
    threading.Thread(target=query, daemon=True).start()
    try: success, value = result.get(timeout=5)
    except queue.Empty: raise TimeoutError('System DNS exceeded 5 seconds')
    if not success: raise value
    return list(dict.fromkeys(item[4][0] for item in value))

def fetch(raw, max_bytes=MAX_BYTES):
    start = time.monotonic()
    trace = []
    for hop in range(4):
        u = checked_url(raw)
        answers = resolve(u.hostname)
        safe = [ip for ip in answers if public_ip(ip)]
        trace.append({'host': u.hostname, 'dns': [{'ip': ip, 'public': public_ip(ip)} for ip in answers]})
        if not safe: raise ValueError('DNS returned no public address: ' + ', '.join(answers))
        # At most four routes and a bounded deadline; do not hammer a failed host.
        failures = []
        response = None
        for ip in safe[:4]:
            if time.monotonic() - start > 24: break
            connection = PinnedHTTPS(u.hostname, ip)
            try:
                target = urllib.parse.urlunsplit(('', '', u.path or '/', u.query, ''))
                connection.request('GET', target, headers={'User-Agent': 'QiduReader-source-audit/1.0', 'Accept': 'application/json,text/plain;q=0.8,text/html;q=0.5', 'Accept-Encoding': 'identity'})
                response = connection.getresponse()
                status = response.status
                if status in (301, 302, 303, 307, 308):
                    location = response.getheader('Location')
                    if not location: raise ValueError('Redirect without Location')
                    raw = urllib.parse.urljoin(raw, location)
                    checked_url(raw)
                    trace[-1]['http'] = status
                    break
                if status != 200: raise ValueError('HTTP ' + str(status))
                chunks = []; count = 0
                while True:
                    if time.monotonic() - start > 24: raise TimeoutError('Request total budget exceeded')
                    chunk = response.read1(min(65536, max_bytes + 1 - count))
                    if not chunk: break
                    count += len(chunk); chunks.append(chunk)
                    if count > max_bytes: raise ValueError('Response size limit exceeded')
                body = b''.join(chunks)
                if len(body) > max_bytes: raise ValueError('Response size limit exceeded')
                return body, {'status': status, 'final_url': raw, 'route': ip, 'trace': trace, 'elapsed_ms': round((time.monotonic()-start)*1000)}
            except (OSError, http.client.HTTPException, ValueError) as exc:
                failures.append(type(exc).__name__ + ': ' + str(exc)[:180])
                if isinstance(exc, ssl.SSLCertVerificationError) or isinstance(exc, ValueError): raise
            finally: connection.close()
        else:
            raise OSError('; '.join(failures) or 'No route attempted')
        if response is None or response.status not in (301, 302, 303, 307, 308):
            raise OSError('; '.join(failures) or 'Request deadline exceeded')
    raise ValueError('Redirect limit exceeded')

def parse_repository(body):
    try: value = json.loads(body.decode('utf-8-sig'))
    except (UnicodeError, json.JSONDecodeError) as exc: raise ValueError('Not valid UTF-8 JSON repository') from exc
    rows = value if isinstance(value, list) else [value]
    if not rows or len(rows) > 20000 or not any(isinstance(x, dict) and 'bookSourceUrl' in x for x in rows):
        raise ValueError('No source objects in repository')
    return [x for x in rows if isinstance(x, dict)]

def inspect_source(source, repository, checked_at):
    raw = json.dumps(source, sort_keys=True, ensure_ascii=False, separators=(',', ':'))
    url = source.get('bookSourceUrl', '')
    host = urllib.parse.urlsplit(str(url)).hostname or ''
    label = str(source.get('bookSourceName', '')) + ' ' + str(source.get('bookSourceGroup', ''))
    audience = 'female' if any(x in label for x in ['女频', '言情', '女生']) else 'light_novel' if any(x in label for x in ['轻小说', '轻文']) else 'male' if any(x in label for x in ['男频', '男生']) else 'unknown'
    rules = {key: source.get(key) for key in ['searchUrl', 'ruleSearch', 'ruleBookInfo', 'ruleToc', 'ruleContent']}
    functional = {key: value for key, value in source.items() if key.startswith('rule') or key in ['bookSourceUrl', 'bookSourceType', 'searchUrl', 'header', 'loginUrl', 'jsLib']}
    rule_json = json.dumps(functional, sort_keys=True, ensure_ascii=False, separators=(',', ':'))
    signals = []
    for marker, reason in [('@js:', 'javascript'), ('<js>', 'javascript'), ('@xpath:', 'xpath'), ('##', 'regex_replace'), ('webView', 'dynamic_webview')]:
        if marker in raw: signals.append(reason)
    if source.get('header'): signals.append('custom_headers')
    if source.get('loginUrl'): signals.append('login')
    if not str(url).startswith('https://'): signals.append('non_https')
    return {'name': source.get('bookSourceName', ''), 'url': url, 'host': host, 'audience': audience,
        'audience_evidence': label if audience != 'unknown' else '', 'genres': [],
        'source_id': hashlib.sha256((host + '\n' + str(source.get('bookSourceName', ''))).encode()).hexdigest(),
        'rule_sha256': hashlib.sha256(rule_json.encode()).hexdigest(), 'document_sha256': hashlib.sha256(raw.encode()).hexdigest(), 'repository': repository, 'checked_at': checked_at,
        'rules': rules, 'capability_flags': sorted(set(signals)), 'live_status': 'untested', 'enabled': False}

def summary(rows):
    return {'entries': len(rows), 'unique_sites': len({x['host'] for x in rows}), 'unique_rules': len({x['rule_sha256'] for x in rows}),
        'duplicate_rules': len(rows)-len({x['rule_sha256'] for x in rows})}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--out', type=pathlib.Path, required=True)
    parser.add_argument('--url', action='append', help='Default: the eight requested source repositories')
    args = parser.parse_args(); args.out.mkdir(parents=True, exist_ok=True)
    now = datetime.datetime.now(datetime.timezone.utc).isoformat()
    inventory = []; reports = []
    for index, url in enumerate(args.url or REPOSITORIES):
        start = time.monotonic(); record = {'repository': url, 'checked_at': now, 'transport': 'direct_pinned_https', 'status': 'failed'}
        try:
            body, info = fetch(url); rows = parse_repository(body)
            (args.out / ('repository-%02d.json' % index)).write_bytes(body)
            imported = [inspect_source(row, url, now) for row in rows]
            inventory.extend(imported); record.update(info); record.update({'status': 'downloaded_json', 'sources': len(imported)})
        except Exception as exc: record['error'] = type(exc).__name__ + ': ' + str(exc)[:400]
        record['elapsed_ms'] = round((time.monotonic()-start)*1000)
        reports.append(record); print(json.dumps(record, ensure_ascii=False), flush=True)
        time.sleep(.5)
    result = {'schema_version': 1, 'checked_at': now, 'repositories': reports, 'summary': summary(inventory), 'sources': inventory,
        'notes': ['Inventory does not establish live site compatibility, authorization, or publication readiness.', 'All imported entries stay disabled and untested.', 'Audience is inferred only from explicit name/group labels; genre stays unknown.']}
    (args.out / 'inventory.json').write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding='utf-8')

if __name__ == '__main__': main()
