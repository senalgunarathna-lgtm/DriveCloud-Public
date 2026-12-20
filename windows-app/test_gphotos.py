import json
import os
import tempfile
import unittest
from unittest import mock

import drivecloud_gphotos as gp


class HelperTests(unittest.TestCase):
    def test_safe_name_strips_bad_characters(self):
        self.assertEqual(gp.safe_name('a/b:c*.jpg'), 'a_b_c_.jpg')
        self.assertEqual(gp.safe_name(''), 'photo')

    def test_unique_path_adds_number(self):
        with tempfile.TemporaryDirectory() as d:
            open(os.path.join(d, 'x.jpg'), 'w').close()
            self.assertTrue(gp.unique_path(d, 'x.jpg').endswith('x (1).jpg'))

    def test_imported_roundtrip(self):
        with tempfile.TemporaryDirectory() as d:
            self.assertEqual(gp.load_imported(d), set())
            gp.save_imported(d, {'a', 'b'})
            self.assertEqual(gp.load_imported(d), {'a', 'b'})

    def test_auth_link_has_read_only_scope_and_pkce(self):
        link = gp.auth_link('cid', 'http://127.0.0.1:1/callback', 'chal', 'st')
        self.assertIn('photospicker.mediaitems.readonly', link)
        self.assertIn('code_challenge_method=S256', link)
        self.assertIn('access_type=offline', link)


class ImportTests(unittest.TestCase):
    def test_run_import_downloads_new_items_and_skips_old(self):
        items = [
            {'id': 'one', 'mediaFile': {'baseUrl': 'http://x/1', 'filename': 'IMG_1.jpg'}},
            {'id': 'two', 'mediaFile': {'baseUrl': 'http://x/2', 'filename': 'IMG_2.jpg'}},
        ]
        calls = []

        def fake_request(method, url, token=None, body=None, form=None, timeout=60):
            calls.append((method, url))
            if url.endswith('/sessions'):
                return json.dumps({'id': 'S', 'pickerUri': 'http://picker',
                                   'pollingConfig': {'pollInterval': '1s'}}).encode(), {}
            if '/sessions/S' in url and method == 'GET':
                return json.dumps({'mediaItemsSet': True}).encode(), {}
            if '/mediaItems' in url:
                return json.dumps({'mediaItems': items}).encode(), {}
            return b'{}', {}

        class FakeResp:
            def __init__(self, data):
                self.data = data

            def read(self, n=-1):
                out, self.data = self.data, b''
                return out

            def __enter__(self):
                return self

            def __exit__(self, *a):
                return False

        with tempfile.TemporaryDirectory() as d:
            token_file = os.path.join(d, 'tok.json')
            with open(token_file, 'w') as f:
                json.dump({'refresh_token': 'r'}, f)
            gp.save_imported(os.path.join(d, 'out'), {'one'})
            with mock.patch.object(gp, '_request', side_effect=fake_request), \
                    mock.patch.object(gp, 'refresh_access', return_value='tok'), \
                    mock.patch.object(gp.urllib.request, 'urlopen', return_value=FakeResp(b'DATA')), \
                    mock.patch.object(gp.time, 'time', return_value=0), \
                    mock.patch.object(gp.time, 'sleep', return_value=None):
                counts = gp.run_import('cid', 'sec', os.path.join(d, 'out'), token_file,
                                       log=lambda *a: None, ask_user=lambda url: True)
            self.assertEqual(counts, {'found': 2, 'imported': 1, 'skipped': 1, 'failed': 0})
            self.assertTrue(os.path.exists(os.path.join(d, 'out', 'IMG_2.jpg')))
            self.assertIn(('DELETE', 'https://photospicker.googleapis.com/v1/sessions/S'), calls)


if __name__ == '__main__':
    unittest.main()
