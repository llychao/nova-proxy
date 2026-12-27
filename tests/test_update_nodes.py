import unittest
from unittest.mock import patch
from cron import update_nodes as job


def node(i):
    return dict(idx=i, host=f"10.{i}.0.1", port=443, ms=100, source=str(i % 4))


class NodeTests(unittest.TestCase):
    @patch.object(job.http.client, "HTTPSConnection")
    def test_requires_204_over_tunnel(self, connection):
        conn = connection.return_value
        response = conn.getresponse.return_value.__enter__.return_value
        for status in [200, 302, 204]:
            response.status = status
            self.assertEqual(job.probe(20000, job.TEST_URL) > 0, status == 204)
        conn.set_tunnel.assert_called_with("www.gstatic.com", 443)
        self.assertEqual(conn.close.call_count, 3)

    @patch.object(job, "real_test")
    def test_stability_and_secondary_outage(self, test):
        def sample(item, url, deadline):
            values = [102, 420, -1, 100] if url == job.TEST_URL else [120, 120, 120, -1]
            return dict(item, ms=values[item["idx"]])
        test.side_effect = sample
        ranked = job.rank_retests([node(i) for i in range(4)])
        self.assertEqual([x["idx"] for x in ranked], [0, 3, 1])
        self.assertEqual(ranked[0]["samples_ms"], [100, 102, 120])
        self.assertFalse(ranked[1]["dual_site"])

    def test_default_does_not_force_slow_protocol(self):
        pool = [dict(node(i), protocol="ss") for i in range(10)]
        pool.extend([pool[0], dict(node(10), protocol="vless", ms=4000)])
        picks = job.select_diverse(pool, 9, 1, 3, by_protocol=False)
        self.assertEqual(len({x["host"] for x in picks}), 9)
        self.assertTrue(all(x["ms"] == 100 for x in picks))

    @patch.object(job, "backup_previous_nodes")
    @patch.object(job, "SOURCES", {"mock": "mock"})
    @patch.object(job, "fetch_source", return_value=("mock", [], "mock"))
    @patch.object(job, "java_speed_configs", return_value=[])
    def test_preserve_snapshot(self, parser, source, backup):
        with self.assertRaises(SystemExit):
            job.main()
        backup.assert_not_called()

    def test_publish(self):
        import json
        import tempfile
        from pathlib import Path

        rows = [dict(node(i), name=str(i), raw=f"ss://test{i}") for i in range(12)]
        with tempfile.TemporaryDirectory() as tmp, patch.multiple(
            job, OUTPUT_DIR=tmp, SOURCES={"mock": "mock"},
            fetch_source=lambda _: ("mock", [x["raw"] for x in rows], "mock"),
            java_speed_configs=lambda _: rows, tcp_open=lambda x: x,
            real_test=lambda x, url, deadline: dict(x, ms=100 + x["idx"]),
        ):
            job.main()
            picks = Path(tmp, "nodes.txt").read_text().splitlines()
            candidates = Path(tmp, "candidates.txt").read_text().splitlines()
            meta = json.loads(Path(tmp, "nodes-meta.json").read_text())
            self.assertEqual(len(picks), 9)
            self.assertEqual(picks, candidates[:9])
            self.assertEqual(len(set(candidates)), 12)
            self.assertEqual(meta["dual_site"], 12)
