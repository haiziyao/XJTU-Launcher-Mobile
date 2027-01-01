"""Public Preview contract shared by the release job and the restricted site receiver."""
import hashlib
import http.client
import json
from urllib.parse import urlsplit

SITE = 'xjtu-launcher.cn'
MIRROR = 'dl.xjtu-launcher.cn'
PATHS = {'android': 'mobile/preview/', 'ios': 'mobile/ios/preview/'}
APPS = {'android': 'cn.xjtu.launcher.preview', 'ios': 'cn.xjtu.launcher.ios.preview'}
SUFFIX = {'android': 'arm64.apk', 'ios': 'unsigned.ipa'}


def verify(ok, message):
    if not ok:
        raise ValueError(message)


def sha(data):
    return hashlib.sha256(data).hexdigest()


def filename(kind, code):
    return f'Launcher-0.1.0-preview.{code}-{SUFFIX[kind]}'


def check(kind, m, data, previous):
    code = m['versionCode']
    verify(type(previous) is int and type(code) is int and 0 < previous < code <= 2100000000,
           'Build must increase')
    verify(m['channel'] == 'preview' and m['applicationId'] == APPS[kind]
           and m['versionName'] == f'0.1.0-preview.{code}'
           and m['url'] == f'https://{SITE}/{PATHS[kind]}{filename(kind, code)}', 'Invalid Preview identity')
    verify(1000000 < len(data) == m['bytes'] <= 80000000 and sha(data) == m['sha256'], 'Package mismatch')
    verify(isinstance(m['notes'], str) and 0 < len(m['notes']) <= 1100, 'Missing notes')
    if kind == 'android':
        verify(m['minSdk'] == 26 and m['abi'] == 'arm64-v8a', 'Android target changed')
    else:
        verify(m['signed'] is False and m['architecture'] == 'arm64' and m['minimumOSVersion'] == '16.0',
               'Unexpected iOS build')


def check_source(source, m):
    app, = source['apps']
    entry, = app['versions']
    verify(app['bundleIdentifier'] == m['applicationId'] and entry['version'] == '0.1.0'
           and entry['buildVersion'] == str(m['versionCode']) and entry['marketingVersion'] == m['versionName']
           and entry['downloadURL'] == m['url'] and entry['size'] == m['bytes']
           and entry['localizedDescription'] == m['notes'], 'iOS source mismatch')


def fetch(host, path, limit, head=False):
    connection = http.client.HTTPSConnection(host, timeout=60)
    try:
        connection.request('HEAD' if head else 'GET', path, headers={'Cache-Control': 'no-cache'})
        response = connection.getresponse()
        if head:
            verify(response.status == 302, 'Download gateway did not redirect')
            return urlsplit(response.getheader('Location', ''))
        verify(response.status == 200, f'HTTP {response.status} from {host}')
        data = response.read(limit + 1)
        verify(len(data) <= limit, 'Response too large')
        return data
    finally:
        connection.close()


def downloads(kind, m):
    name = filename(kind, m['versionCode'])
    path = f'/{kind}-preview/{name}'
    # Signed links expire quickly. Finish the slower origin read before requesting one.
    origin = fetch(SITE, '/' + PATHS[kind] + name, m['bytes'])
    verify(len(origin) == m['bytes'] and sha(origin) == m['sha256'], 'Origin mismatch')
    redirect = fetch(SITE, '/download' + path, 0, True)
    verify(redirect.scheme == 'https' and redirect.netloc == MIRROR and redirect.path == path
           and not redirect.fragment, 'Unexpected download route')
    data = fetch(MIRROR, path + '?' + redirect.query, m['bytes'])
    verify(len(data) == m['bytes'] and sha(data) == m['sha256'], 'OSS mismatch')


def live(kind, m):
    verify(json.loads(fetch(SITE, '/' + PATHS[kind] + 'latest.json', 65536)) == m, 'Published manifest differs')
    if kind == 'ios':
        check_source(json.loads(fetch(SITE, '/mobile/ios/source.json', 131072)), m)
    link = f"/download/{kind}-preview/{filename(kind, m['versionCode'])}"
    verify(link.encode() in fetch(SITE, '/' + kind + '/', 1024 * 1024), 'Download page differs')
    downloads(kind, m)
