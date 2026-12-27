#!/usr/bin/env python3
"""Fetch free share links, test each with Xray, and publish the fastest 9 nodes."""
import base64
import concurrent.futures
import datetime
import json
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


def real_test(item):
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
            t = time.time()
            op = urllib.request.build_opener(urllib.request.ProxyHandler({
                "http": f"http://127.0.0.1:{port}", "https": f"http://127.0.0.1:{port}",
            }))
            try:
                r = op.open(TEST_URL, timeout=7)
                r.read(1)
                r.close()
                ms = int((time.time() - t) * 1000)
            except Exception:
                pass
    except Exception:
        pass
    finally:
        if proc:
            proc.terminate()
            try:
                proc.wait(1)
            except Exception:
                proc.kill()
        try:
            os.unlink(f.name)
        except Exception:
            pass
    item["ms"] = ms
    return item


def select_diverse(results, limit, subnet_cap=2, source_cap=0):
    """Round-robin across protocols so one family (e.g. SS) cannot dominate."""
    buckets = {}
    for item in results:
        buckets.setdefault(item.get("protocol", "?"), []).append(item)
    for bucket in buckets.values():
        bucket.sort(key=lambda x: x["ms"])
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
        for item in sorted(results, key=lambda x: x["ms"]):
            if len(selected) >= limit:
                break
            take(item, max(4, subnet_cap * 2))
    return selected[:limit]


def main():
    os.makedirs(OUTPUT_DIR, exist_ok=True)
    backup_previous_nodes()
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
    with concurrent.futures.ThreadPoolExecutor(max_workers=12) as ex:
        for item in ex.map(real_test, opened):
            if item["ms"] >= 0:
                results.append(item)
                print(f"OK {item['ms']} {item['name'][:40]}", flush=True)
    results.sort(key=lambda x: x["ms"])
    picked = select_diverse(results, 9, subnet_cap=1)
    if not picked:
        print("No working nodes; keeping previous nodes.txt", file=sys.stderr)
        sys.exit(1)

    # Larger, diversified candidate pool: the GitHub runner network is not the
    # user's mobile network, so the App re-tests these locally and keeps the
    # fastest reachable 9. Round-robin by protocol, max 2 per IPv4 /16, and
    # cap each source at 1/3 of the pool to avoid one provider dominating.
    candidates = select_diverse(results, 240, subnet_cap=2, source_cap=80)

    with open(os.path.join(OUTPUT_DIR, "nodes.txt"), "w", encoding="utf-8") as f:
        for item in picked:
            f.write(item["raw"].strip() + "\n")
    with open(os.path.join(OUTPUT_DIR, "candidates.txt"), "w", encoding="utf-8") as f:
        for item in candidates:
            f.write(item["raw"].strip() + "\n")
    meta = {
        "updated_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "test_url": TEST_URL,
        "tested": len(opened),
        "working": len(results),
        "candidate_count": len(candidates),
        "picked": [{
            "name": item["name"], "host": item["host"], "port": item["port"],
            "protocol": item.get("protocol", ""), "source": item.get("source", ""),
            "latency_ms": item["ms"],
        } for item in picked],
    }
    with open(os.path.join(OUTPUT_DIR, "nodes-meta.json"), "w", encoding="utf-8") as f:
        json.dump(meta, f, ensure_ascii=False, indent=2)
        f.write("\n")
    print(f"picked {len(picked)} nodes; candidates {len(candidates)}; best {picked[0]['ms']} ms", flush=True)


if __name__ == "__main__":
    main()
