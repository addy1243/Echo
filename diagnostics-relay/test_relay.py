import unittest
from unittest.mock import Mock, patch

import relay

SAMPLE = (b'1|android|0.2.13|35|PLAYBACK|2004|403|PlaybackException,IOException|'
          b'EchoPlaybackService:322,Main:10|PLAY,OFFLINE,ERROR')


class Publishing(unittest.TestCase):
    def setUp(self):
        self.db = relay.database(':memory:')
        self.addCleanup(self.db.close)
        self.names = relay.sources()
        self.send = Mock(return_value=42)

    def accept(self, data=SAMPLE):
        relay.record(self.db, relay.parse(data, self.names))

    def test_coalesce_and_refresh(self):
        self.accept()
        relay.flush(self.db, self.send, 100000)
        self.send.assert_called_once()
        self.assertIsNone(self.send.call_args.args[0])
        for _ in range(100):
            self.accept(SAMPLE.replace(b'2004', b'-1').replace(b'322', b'3'))
        relay.flush(self.db, self.send, 110000)
        self.send.assert_called_once()
        relay.flush(self.db, self.send, 200000)
        number, payload = self.send.call_args.args
        self.assertEqual(number, 42)
        self.assertEqual(set(payload), {'body'})
        self.assertIn('101', payload['body'])
        self.assertIn('Code: -1', payload['body'])
        relay.flush(self.db, self.send, 300000)
        self.assertEqual(self.send.call_count, 2)

    def test_recent_distinct_contexts(self):
        for status in (401, 403, 429, 502, 503, 504, 504):
            self.accept(SAMPLE.replace(b'403', str(status).encode()))
        relay.flush(self.db, self.send, 100000)
        body = self.send.call_args.args[1]['body']
        self.assertIn('reports: 7', body)
        self.assertEqual([line.split('HTTP: ')[1] for line in body.splitlines() if 'HTTP: ' in line],
                         ['504', '503', '502', '429', '403'])

    def test_uncertain_create_is_not_replayed(self):
        self.accept()
        self.send.side_effect = TimeoutError
        relay.flush(self.db, self.send, 100000)
        self.accept()
        relay.flush(self.db, self.send, 200000)
        self.send.assert_called_once()

    def test_distinct_create_spacing(self):
        for platform in [b'android', b'windows']:
            self.accept(SAMPLE.replace(b'android', platform))
        for now in (100000, 110000, 122000):
            relay.flush(self.db, self.send, now)
        self.assertEqual(self.send.call_count, 2)

    @patch('http.client.HTTPSConnection')
    def test_fixed_destination_no_redirect(self, connection):
        client = connection.return_value
        response = client.getresponse.return_value
        response.status = 302
        with self.assertRaises(OSError):
            relay.github('fake', None, {})
        connection.assert_called_once_with('api.github.com', timeout=5)
        client.request.assert_called_once()
        self.assertEqual(client.request.call_args.args[:2], ('POST', '/repos/addy1243/Echo/issues'))
        response.status = 200
        response.read.return_value = b'{"number":42}'
        self.assertEqual(relay.github('fake', 42, {}), 42)
        self.assertEqual(client.request.call_args.args[:2], ('PATCH', '/repos/addy1243/Echo/issues/42'))


class Validation(unittest.TestCase):
    def test_contract(self):
        names = relay.sources()
        self.assertIn('Main', names)
        self.assertIn('EchoPlaybackService', names)
        self.assertEqual(relay.parse(SAMPLE, names)[0], 'android PLAYBACK PlaybackException')
        relay.parse(b'1|windows|999.0.1|0|CRASH|-99999|0|Unknown|-|START', names)
        for i, value in enumerate(['2', 'other', '0.2.1000', '-1', 'BAD', '100000', '99',
                                   'IOException,Secret', 'NotARealFile:5', 'PLAY,@someone']):
            fields = SAMPLE.split(b'|')
            fields[i] = value.encode()
            with self.assertRaises(ValueError, msg=value):
                relay.parse(b'|'.join(fields), names)
        for bad in [SAMPLE + suffix for suffix in (b'\n', b'|', b'\xff', b',PLAY'*14, b'a'*1024)] + [
                SAMPLE.replace(b'322', b'100000'), SAMPLE.replace(b'Main:10', b'Main:0,'*4+b'Main:0'),
                SAMPLE.replace(b'IOException', b'Error,Exception,Error'), SAMPLE.replace(b'403', b'600')]:
            with self.assertRaises(ValueError):
                relay.parse(bad, names)


class Endpoint(unittest.TestCase):
    def setUp(self):
        self.db = relay.database(':memory:')
        self.addCleanup(self.db.close)
        self.server = relay.Server(self.db, relay.sources(), Mock(), port=0)
        self.addCleanup(self.server.server_close)

    def post(self, data=SAMPLE, path='/v1/errors', headers=None):
        import http.client
        client = http.client.HTTPConnection(*self.server.server_address, timeout=2)
        try:
            client.request('POST', path, data, headers or {'Content-Type': 'text/plain; charset=UTF-8'})
            self.server.handle_request()
            return client.getresponse().status
        finally:
            client.close()

    @patch('sys.stderr')
    def test_boundary(self, stderr):
        self.assertEqual(self.server.server_address[0], '127.0.0.1')
        self.assertEqual(self.post(), 202)
        self.assertEqual(self.post(path='/v1/errors?secret'), 404)
        self.assertEqual(self.post(data=b'x'*1025), 413)
        self.assertEqual(self.post(data=SAMPLE+b'\n'), 400)
        self.assertEqual(self.post(headers={'Content-Type': 'application/json'}), 415)
        self.assertEqual(self.post(headers={'Content-Type': 'text/plain', 'Transfer-Encoding': 'chunked'}), 400)
        self.assertEqual(self.db.execute('SELECT hits FROM reports').fetchall(), [(1,)])
        stderr.write.assert_not_called()

    @patch('relay.time.monotonic', return_value=100)
    def test_rate_limit(self, clock):
        for _ in range(60):
            self.assertEqual(self.post(), 202)
        self.assertEqual(self.post(), 429)
        clock.return_value += 60
        self.assertEqual(self.post(), 202)


class Restart(unittest.TestCase):
    def test_issue_and_limits_survive_restart(self):
        from contextlib import closing
        from tempfile import TemporaryDirectory
        from pathlib import Path
        with TemporaryDirectory(dir=Path(__file__).resolve().parent) as tmp:
            path = Path(tmp) / 'test.db'
            send = Mock(return_value=73)
            names = relay.sources()
            with closing(relay.database(path)) as db:
                relay.record(db, relay.parse(SAMPLE, names))
                relay.flush(db, send, 100000)
            with closing(relay.database(path)) as db:
                relay.record(db, relay.parse(SAMPLE, names))
                relay.record(db, relay.parse(SAMPLE.replace(b'PLAYBACK', b'SYNC'), names))
                relay.flush(db, send, 110000)
                send.assert_called_once()
                relay.flush(db, send, 200000)
                self.assertEqual(send.call_args.args[0], None)
                relay.flush(db, send, 200001)
                self.assertEqual(send.call_count, 2)
                relay.flush(db, send, 202000)
                self.assertEqual(send.call_args.args[0], 73)

    @patch('http.client.HTTPSConnection')
    def test_unsafe_issue_reference(self, connection):
        response = connection.return_value.getresponse.return_value
        response.status = 201
        for invalid in [b'true', b'0', b'"1/comments"']:
            response.read.return_value = b'{"number":' + invalid + b'}'
            with self.assertRaises(ValueError):
                relay.github('fake', None, {})
        with self.assertRaises(ValueError):
            relay.github('fake', '1/comments', {})
