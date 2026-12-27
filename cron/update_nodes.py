#!/usr/bin/env python3
"""Fetch free share links, test each with Xray, and publish stable nodes for mobile retesting."""
import base64
import concurrent.futures
import datetime
import http.client
import json
import urllib.parse
import os
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import time
import urllib.request

XRAY = os.environ.get("XRAY_BIN", "cron/bin/xray")
TEST_URL = "https://www.gstatic.com/generate_204"
SECOND_URL = "https://cp.cloudflare.com/generate_204"
OUTPUT_DIR = "assets"
HISTORY_DIR = "nodes-history"
BJ = datetime.timezone(datetime.timedelta(hours=8))
SOURCES = {
    "v2free": "https://raw.githubusercontent.com/free-nodes/v2rayfree/main/sub",
    "aiboboxx": "https://raw.githubusercontent.com/aiboboxx/v2rayfree/main/v2",
    "mfuu": "https://raw.githubusercontent.com/mfuu/v2ray/master/v2ray",
    "ripao": "https://raw.githubusercontent.com/ripaojiedian/freenode/main/sub",
    "pawdroid": "https://raw.githubusercontent.com/Pawdroid/Free-servers/main/sub",
    "ermaozi": "https://raw.githubusercontent.com/ermaozi/get_subscribe/main/subscribe/v2ray.txt",
    "nomorewalls": "https://raw.githubusercontent.com/peasoft/NoMoreWalls/master/list.txt",
    "freefq": "https://raw.githubusercontent.com/freefq/free/master/v2",
    "eternity": "https://raw.githubusercontent.com/mahdibland/V2RayAggregator/master/Eternity.txt",
}
PREFIXES = ["", "https://ghproxy.net/", "https://gh-proxy.com/"]


def backup_previous_nodes():
    """Move the previous daily snapshot into nodes-history and keep latest 3."""
    current = os.path.join(OUTPUT_DIR, "nodes.txt")
    if not os.path.isfile(current) or os.path.getsize(current) == 0:
        return
    old_date = None
    try:
        with open(os.path.join(OUTPUT_DIR, "nodes-meta.json"), encoding="utf-8") as f:
            meta = json.load(f)
        dt = datetime.datetime.strptime(meta["updated_at"], "%Y-%m-%dT%H:%M:%SZ")
        dt = dt.replace(tzinfo=datetime.timezone.utc).astimezone(BJ)
        old_date = dt.strftime("%Y%m%d")
    except Exception:
        old_date = (datetime.datetime.now(BJ) - datetime.timedelta(days=1)).strftime("%Y%m%d")
    os.makedirs(HISTORY_DIR, exist_ok=True)
    # Same-day manual runs overwrite the same dated backup; never add suffixes.
    shutil.copyfile(current, os.path.join(HISTORY_DIR, f"nodes{old_date}.txt"))
    backups = sorted(
        name for name in os.listdir(HISTORY_DIR)
        if re.fullmatch(r"nodes\d{8}\.txt", name)
    )
    for name in backups[:-3]:
        os.remove(os.path.join(HISTORY_DIR, name))


def decode_body(text):
    text = text.strip()
    if "://" in text:
        return text
    try:
        compact = re.sub(r"\s+", "", text)
        decoded = base64.b64decode(compact + "=" * (-len(compact) % 4)).decode("utf-8", "replace")
        return decoded if "://" in decoded else text
    except Exception:
        return text


def fetch_source(item):
    name, raw_url = item
    err = ""
    for prefix in PREFIXES:
        try:
            req = urllib.request.Request(prefix + raw_url, headers={"User-Agent": "Mozilla/5.0 NovaNodes/1.0"})
            data = urllib.request.urlopen(req, timeout=20).read(4_000_000)
            text = decode_body(data.decode("utf-8", "replace"))
            lines = [x.strip() for x in text.splitlines() if "://" in x]
            if lines:
                return name, lines, prefix or "raw"
            err = "no links"
        except Exception as e:
            err = str(e)[:100]
    return name, [], err


def java_speed_configs(lines):
    p = subprocess.run(
        ["java", "-Dfile.encoding=UTF-8", "-cp", "cron/classes", "com.dsh.novaproxy.ProxyConfig", "--batch-speed"],
        input="\n".join(lines), text=True, capture_output=True, timeout=120,
    )
    if p.returncode != 0:
        print(p.stderr[-2000:], file=sys.stderr)
    out = []
    for line in p.stdout.splitlines():
        try:
            out.append(json.loads(line))
        except Exception:
            pass
    return out


def tcp_open(item, timeout=1.0):
    s = socket.socket()
    s.settimeout(timeout)
    try:
        s.connect((item["host"], item["port"]))
        return item
    except Exception:
        return None
    finally:
        s.close()


def probe(port, url):
    # Explicit CONNECT prevents NO_PROXY from bypassing the node.
    target = urllib.parse.urlsplit(url)
    conn = http.client.HTTPSConnection("127.0.0.1", port, timeout=5)
    try:
        conn.set_tunnel(target.hostname, 443)
        start = time.monotonic()
        conn.request("GET", target.path)
        with conn.getresponse() as response:
            if response.status != 204:
                return -1
            return max(1, round((time.monotonic() - start) * 1000))
    finally:
        conn.close()


def real_test(item, url=TEST_URL, deadline=None):
    if deadline is not None and time.monotonic() >= deadline:
        return dict(item, ms=-1, skipped=True)
    idx = item["idx"]
    port = 20000 + (idx % 20000)
    cfg = item["cfg"]
    cfg["log"] = {"loglevel": "error"}
    cfg["inbounds"] = [{
        "tag": "local-http", "listen": "127.0.0.1", "port": port, "protocol": "http",
        "settings": {"allowTransparent": False},
    }]
    f = tempfile.NamedTemporaryFile("w", suffix=".json", delete=False)
    json.dump(cfg, f)
    f.close()
    proc = None
    ms = -1
    try:
        proc = subprocess.Popen([XRAY, "run", "-c", f.name], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        ready = False
        for _ in range(50):
            if proc.poll() is not None:
                break
            s = socket.socket()
            s.settimeout(0.2)
            try:
                s.connect(("127.0.0.1", port))
                s.close()
                ready = True
                break
            except Exception:
                s.close()
                time.sleep(0.05)
        if ready:
            ms = probe(port, url)
    except Exception:
        pass
    finally:
        if proc:
            proc.terminate()
            try:
                proc.wait(1)
            except Exception:
                proc.kill()
                proc.wait()
        try:
            os.unlink(f.name)
        except Exception:
            pass
    return dict(item, ms=ms)


def rank_retests(pool, deadline=None):
    # Separate rounds create fresh tunnels and avoid measuring a warm connection.
    with concurrent.futures.ThreadPoolExecutor(max_workers=12) as ex:
        repeat = list(ex.map(lambda x: real_test(x, TEST_URL, deadline), pool))
        stable = [(a, b) for a, b in zip(pool, repeat) if b["ms"] > 0]
        secondary = list(ex.map(lambda pair: real_test(pair[0], SECOND_URL, deadline), stable))
    ranked = []
    for (first, second), other in zip(stable, secondary):
        a, b, c = first["ms"], second["ms"], other["ms"]
        jitter = abs(a - b)
        # Bound the secondary penalty so a site outage cannot empty the pool.
        ranked.append(dict(first, ms=round((a + b) / 2), samples_ms=[a, b, c],
                           jitter_ms=jitter, score=max(a, b) + jitter + (min(c, 2000) // 4 if c > 0 else 500),
                           dual_site=c > 0))
    return sorted(ranked, key=quality)


def quality(item):
    return item.get("score", item["ms"])


def select_diverse(results, limit, subnet_cap=2, source_cap=0, by_protocol=True):
    """Round-robin across protocols so one family (e.g. SS) cannot dominate."""
    buckets = {}
    for item in results:
        buckets.setdefault(item.get("protocol", "?") if by_protocol else "all", []).append(item)
    for bucket in buckets.values():
        bucket.sort(key=quality)
    priority = ["vless", "vmess", "trojan", "ss"]
    order = [p for p in priority if p in buckets] + [p for p in buckets if p not in priority]
    queues = [buckets[p] for p in order]
    positions = [0] * len(queues)
    selected = []
    endpoints = set()
    subnet_count = {}
    source_count = {}

    def take(item, sc):
        endpoint = f"{item['host']}:{item['port']}"
        if endpoint in endpoints:
            return False
        host = item["host"]
        parts = host.split(".")
        subnet = ".".join(parts[:2]) if len(parts) == 4 and all(x.isdigit() for x in parts) else host
        if subnet_count.get(subnet, 0) >= sc:
            return False
        src = item.get("source", "")
        if source_cap and source_count.get(src, 0) >= source_cap:
            return False
        endpoints.add(endpoint)
        subnet_count[subnet] = subnet_count.get(subnet, 0) + 1
        source_count[src] = source_count.get(src, 0) + 1
        selected.append(item)
        return True

    while len(selected) < limit:
        progressed = False
        for i, queue in enumerate(queues):
            while positions[i] < len(queue):
                item = queue[positions[i]]
                positions[i] += 1
                if take(item, subnet_cap):
                    progressed = True
                    break
            if len(selected) >= limit:
                break
        if not progressed:
            break
    if len(selected) < limit:
        source_cap = 0
        for item in sorted(results, key=quality):
            if len(selected) >= limit:
                break
            take(item, max(4, subnet_cap * 2))
    return selected[:limit] if by_protocol else sorted(selected[:limit], key=quality)


def main():
    start = time.monotonic()
    os.makedirs(OUTPUT_DIR, exist_ok=True)
    seen = set()
    line_source = {}
    lines = []
    for name, items, where in concurrent.futures.ThreadPoolExecutor(max_workers=len(SOURCES)).map(fetch_source, SOURCES.items()):
        print(f"source {name}: {len(items)} ({where})", flush=True)
        for line in items:
            key = line.split("#", 1)[0]
            if key not in seen:
                seen.add(key)
                lines.append(line)
                line_source[key] = name
    print(f"unique links: {len(lines)}", flush=True)
    configs = java_speed_configs(lines[:6000])
    for cfg in configs:
        key = cfg["raw"].split("#", 1)[0]
        cfg["source"] = line_source.get(key, "")
        cfg["protocol"] = cfg["raw"].split("://", 1)[0].lower()
    print(f"supported configs: {len(configs)}", flush=True)
    with concurrent.futures.ThreadPoolExecutor(max_workers=64) as ex:
        opened = [x for x in ex.map(tcp_open, configs) if x]
    print(f"tcp open: {len(opened)}", flush=True)
    results = []
    tested = 0
    with concurrent.futures.ThreadPoolExecutor(max_workers=12) as ex:
        for item in ex.map(lambda x: real_test(x, TEST_URL, start + 18 * 60), opened):
            tested += int(not item.get("skipped"))
            if item["ms"] > 0:
                results.append(item)
                print(f"OK {item['ms']} {item['name'][:40]}", flush=True)
    pool = select_diverse(results, 300, subnet_cap=3, source_cap=100)
    ranked = rank_retests(pool, start + 25 * 60)
    # Protocol rotation is useful for local testing, but should never force
    # a slow protocol into the small default list.
    picked = select_diverse(ranked, 9, subnet_cap=1, source_cap=3, by_protocol=False)
    if len(picked) < 9:
        sys.exit(f"Only {len(picked)} stable endpoints; keeping previous snapshots")
    candidates = select_diverse(ranked, 240, subnet_cap=2, source_cap=80)
    # Keep the default nine available for local retesting, even after cap fallback.
    candidates = (picked + [x for x in candidates if x not in picked])[:240]
    backup_previous_nodes()
    with open(os.path.join(OUTPUT_DIR, "nodes.txt"), "w", encoding="utf-8") as f:
        for item in picked:
            f.write(item["raw"].strip() + "\n")
    with open(os.path.join(OUTPUT_DIR, "candidates.txt"), "w", encoding="utf-8") as f:
        for item in candidates:
            f.write(item["raw"].strip() + "\n")
    meta = {
        "updated_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "test_url": TEST_URL,
        "secondary_url": SECOND_URL,
        "retest_pool": len(pool),
        "stable": len(ranked),
        "dual_site": sum(x["dual_site"] for x in ranked),
        "tested": tested,
        "working": len(results),
        "candidate_count": len(candidates),
        "picked": [{
            "name": item["name"], "host": item["host"], "port": item["port"],
            "protocol": item.get("protocol", ""), "source": item.get("source", ""),
            "latency_ms": item["ms"], "samples_ms": item["samples_ms"],
            "jitter_ms": item["jitter_ms"], "dual_site": item["dual_site"],
        } for item in picked],
    }
    with open(os.path.join(OUTPUT_DIR, "nodes-meta.json"), "w", encoding="utf-8") as f:
        json.dump(meta, f, ensure_ascii=False, indent=2)
        f.write("\n")
    print(f"picked {len(picked)} nodes; candidates {len(candidates)}; first {picked[0]['ms']} ms", flush=True)


if __name__ == "__main__":
    main()
