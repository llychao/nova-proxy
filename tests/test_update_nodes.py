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
            self.assertEqual(meta["download_passed"], 12)
            before = {f.name: f.read_bytes() for f in Path(tmp).iterdir()}
            def partial(x, url, deadline):
                return dict(x, ms=-1 if url == job.DOWNLOAD_URL and x["idx"] >= 8 else 100)

            with patch.object(job, "real_test", partial), patch.object(job, "backup_previous_nodes") as backup:
                with self.assertRaisesRegex(SystemExit, "Only 8"):
                    job.main()
                backup.assert_not_called()
            self.assertEqual(before, {f.name: f.read_bytes() for f in Path(tmp).iterdir()})

    @patch.object(job.http.client, "HTTPSConnection")
    def test_download_requires_full_body(self, connection):
        conn = connection.return_value
        r = conn.getresponse.return_value.__enter__.return_value
        r.status = 200
        r.getheader.return_value = None
        r.read1.side_effect = [b"x" * 1024, b""]
        self.assertEqual(job.probe(20001, job.DOWNLOAD_URL), -1)
        r.read1.side_effect = lambda size: b"x" * size
        self.assertGreater(job.probe(20001, job.DOWNLOAD_URL), 0)
        conn.request.assert_called_with("GET", "/__down?bytes=262144")

    @patch.object(job, "real_test")
    def test_reject_single_site_and_download_failure(self, test):
        rows = [dict(node(i), dual_site=i != 0, score=100) for i in range(11)]
        test.side_effect = lambda x, url, deadline: dict(x, ms=-1 if x["idx"] == 1 else 500)
        picked = job.choose_defaults(job.download_finalists(rows, None))
        self.assertEqual({x["idx"] for x in picked}, set(range(2, 11)))
        self.assertEqual(test.call_count, 10)
        self.assertTrue(all(x["download_kib_s"] == 512 for x in picked))

    def test_prefer_different_networks_at_similar_quality(self):
        rows = [dict(node(i), score=100+i, asn=100 if i < 2 else 200, protocol="ss")
                for i in range(3)]
        self.assertEqual([x["idx"] for x in job.choose_defaults(rows)], [0, 2, 1])

    def test_history_by_day_not_by_run(self):
        import json
        import tempfile
        from pathlib import Path
        from datetime import date, timedelta

        today = date(2026, 1, 10)
        row = dict(node(1), raw="ss://example#label", passed=True, score=0)
        with tempfile.TemporaryDirectory() as tmp, patch.object(job, "OUTPUT_DIR", tmp):
            for offset in [7, 1, 0, 0]:
                row["passed"] = offset != 1
                history = job.update_history([row], [row], today - timedelta(days=offset))
                Path(tmp, "nodes-meta.json").write_text(json.dumps({"history": history}))
            self.assertEqual((row["days"], row["passed_days"]), (2, 1))
            self.assertNotIn("ss://", json.dumps(history))

class SelectionTests(unittest.TestCase):
    def test_source_fairness(self):
        sources = [('a', ['1','2','3'], ''), ('b', ['4'], '')]
        self.assertEqual(list(job.interleave_sources(sources)),
                         [('a','1'), ('b','4'), ('a','2'), ('a','3')])

    def test_candidates_exclude_single_site_and_failed_download(self):
        rows = [dict(node(i), dual_site=i != 1) for i in range(4)]
        rows[2]['download_ms'] = -1
        self.assertEqual(job.candidate_pool(rows, rows[:1]), [rows[0], rows[3]])

    def test_protocol_balance_and_quality_floor(self):
        rows = [dict(node(i), score=100, protocol='ss') for i in range(10)]
        rows += [dict(node(i), score=850, protocol='vless') for i in range(10, 14)]
        rows.append(dict(node(14), score=4000, protocol='vmess'))
        picks = job.choose_defaults(rows)
        self.assertEqual(len(picks), 9)
        self.assertEqual(sum(x['protocol'] == 'vless' for x in picks), 4)
        self.assertNotIn(rows[-1], picks)
