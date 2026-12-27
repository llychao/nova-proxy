#!/usr/bin/env python3
"""在手机本地实测候选节点，更新 APK 内置兜底节点 assets/backup_nodes.txt。

用法（在 nova-proxy 目录执行）：
  python3 scripts/update_backup_local.py --dry-run          # 只测试并打印，不改文件
  python3 scripts/update_backup_local.py                    # 测试并更新 assets/backup_nodes.txt
  python3 scripts/update_backup_local.py --build            # 更新并重新构建 APK
  python3 scripts/update_backup_local.py --build --push     # 更新、构建 APK 并推送 backup_nodes.txt
"""
import argparse
import concurrent.futures
import importlib.util
import os
import re
import shutil
import subprocess
import sys
import tempfile
import urllib.request
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CANDIDATES_URL = "https://raw.githubusercontent.com/llychao/nova-proxy/main/assets/candidates.txt"
MIRRORS = ["https://ghproxy.net/", "https://gh-proxy.com/", ""]
XRAY_VERSION = "v26.12.22"


def log(msg):
    print(msg, flush=True)


def find_or_install_xray():
    def works(path):
        if not path or not os.path.isfile(path) or not os.access(path, os.X_OK):
            return False
        try:
            p = subprocess.run([path, "version"], capture_output=True, text=True, timeout=8)
            return p.returncode == 0 and "Xray" in (p.stdout + p.stderr)
        except Exception:
            return False

    env = os.environ.get("XRAY_BIN")
    candidates = [env] if env else []
    candidates += [
        str(Path.home() / ".local/bin/nova-xray"),
        "/tmp/xray-arm64/xray",
        str(ROOT / "cron/bin/xray"),
        shutil.which("xray") or "",
    ]
    for path in candidates:
        if works(path):
            log(f"使用已有 Xray：{path}")
            return path
    # /sdcard 是 FUSE 文件系统，不能直接执行二进制；安装到 /root/.local/bin。
    dest = Path.home() / ".local/bin/nova-xray"
    dest.parent.mkdir(parents=True, exist_ok=True)
    zip_path = Path(tempfile.gettempdir()) / "nova-xray.zip"
    url = f"https://github.com/XTLS/Xray-core/releases/download/{XRAY_VERSION}/Xray-linux-arm64-v8a.zip"
    last_err = None
    for prefix in MIRRORS:
        try:
            log(f"下载 Xray：{(prefix or 'direct') + url}")
            req = urllib.request.Request(prefix + url, headers={"User-Agent": "NovaNodes/1.0"})
            data = urllib.request.urlopen(req, timeout=90).read()
            if len(data) < 1_000_000:
                raise RuntimeError("download too small")
            zip_path.write_bytes(data)
            with zipfile.ZipFile(zip_path) as z:
                member = next(n for n in z.namelist() if os.path.basename(n) == "xray")
                dest.write_bytes(z.read(member))
            os.chmod(dest, 0o755)
            zip_path.unlink(missing_ok=True)
            if works(str(dest)):
                return str(dest)
            raise RuntimeError(f"{dest} 不可执行")
        except Exception as e:
            last_err = e
    raise SystemExit(f"Xray 下载失败：{last_err}\n可手动放置 Xray 可执行文件并用 XRAY_BIN=/path/to/xray 指定")


def ensure_classes():
    src = ROOT / "src/com/dsh/novaproxy/ProxyConfig.java"
    cls = ROOT / "cron/classes/com/dsh/novaproxy/ProxyConfig.class"
    if cls.exists() and cls.stat().st_mtime >= src.stat().st_mtime:
        return
    cls.parent.mkdir(parents=True, exist_ok=True)
    log("编译 ProxyConfig.java …")
    p = subprocess.run(
        ["javac", "-encoding", "UTF-8", "-d", "cron/classes", "src/com/dsh/novaproxy/ProxyConfig.java"],
        cwd=ROOT, capture_output=True, text=True,
    )
    if p.returncode != 0:
        raise SystemExit("编译 ProxyConfig 失败：\n" + p.stderr[-2000:])


def fetch_candidates(input_file):
    if input_file:
        text = Path(input_file).read_text(encoding="utf-8", errors="replace")
        lines = [x.strip() for x in text.splitlines() if "://" in x]
        log(f"读取本地候选：{len(lines)} 个")
        return lines
    last_err = None
    for prefix in MIRRORS:
        url = prefix + CANDIDATES_URL
        try:
            log(f"拉取候选池：{prefix or 'direct'}main/assets/candidates.txt")
            req = urllib.request.Request(url, headers={"User-Agent": "NovaNodes/1.0"})
            text = urllib.request.urlopen(req, timeout=20).read().decode("utf-8", "replace")
            lines = [x.strip() for x in text.splitlines() if "://" in x]
            if lines:
                log(f"在线候选：{len(lines)} 个")
                return lines
            last_err = "empty"
        except Exception as e:
            last_err = e
    local = ROOT / "assets/candidates.txt"
    if local.exists():
        lines = [x.strip() for x in local.read_text(encoding="utf-8").splitlines() if "://" in x]
        log(f"在线拉取失败（{last_err}），改用本地 assets/candidates.txt：{len(lines)} 个")
        return lines
    raise SystemExit(f"拉取候选池失败：{last_err}")


def pick_top9(results):
    # 与 cron 相同的协议/IP 段均衡规则，取手机实测最快且不扎堆的 9 个。
    selected = []
    buckets = {}
    for item in results:
        buckets.setdefault(item.get("protocol", "?"), []).append(item)
    for b in buckets.values():
        b.sort(key=lambda x: x["ms"])
    order = [p for p in ["vless", "vmess", "trojan", "ss"] if p in buckets]
    order += [p for p in buckets if p not in order]
    queues = [buckets[p] for p in order]
    pos = [0] * len(queues)
    endpoints = set()
    subnets = set()
    while len(selected) < 9:
        progressed = False
        for i, q in enumerate(queues):
            while pos[i] < len(q):
                item = q[pos[i]]
                pos[i] += 1
                endpoint = f"{item['host']}:{item['port']}"
                parts = item["host"].split(".")
                subnet = ".".join(parts[:2]) if len(parts) == 4 and all(x.isdigit() for x in parts) else item["host"]
                if endpoint in endpoints or subnet in subnets:
                    continue
                endpoints.add(endpoint)
                subnets.add(subnet)
                selected.append(item)
                progressed = True
                break
            if len(selected) >= 9:
                break
        if not progressed:
            break
    if len(selected) < 9:
        for item in sorted(results, key=lambda x: x["ms"]):
            if len(selected) >= 9:
                break
            endpoint = f"{item['host']}:{item['port']}"
            if endpoint in endpoints:
                continue
            endpoints.add(endpoint)
            selected.append(item)
    return selected[:9]


def build_apk():
    log("构建 APK …")
    p = subprocess.run(["bash", "build.sh"], cwd=ROOT)
    if p.returncode != 0:
        raise SystemExit("构建 APK 失败")
    manifest = (ROOT / "AndroidManifest.xml").read_text(encoding="utf-8")
    ver = re.search(r'android:versionName="([^"]+)"', manifest).group(1)
    src = ROOT / f"build/NovaProxy-v{ver}.apk"
    dest = Path("/sdcard/Download/DSH-Go") / f"NovaProxy-v{ver}.apk"
    shutil.copy2(src, dest)
    log(f"APK 已更新：{dest}")


def push_file(message):
    token = os.environ.get("GITHUB_TOKEN", "")
    if not token:
        try:
            m = re.search(r"ghp_[A-Za-z0-9]+", Path("/root/.agents/AGENTS.md").read_text(encoding="utf-8"))
            token = m.group(0) if m else ""
        except Exception:
            pass
    subprocess.run(["git", "add", "assets/backup_nodes.txt"], cwd=ROOT, check=True)
    if subprocess.run(["git", "diff", "--cached", "--quiet"], cwd=ROOT).returncode == 0:
        log("backup_nodes.txt 无变化，跳过提交")
        return
    subprocess.run(["git", "commit", "-m", message], cwd=ROOT, check=True)
    cmd = ["git"]
    if token:
        import base64
        auth = base64.b64encode(f"x-access-token:{token}".encode()).decode()
        cmd += ["-c", f"http.extraHeader=Authorization: Basic {auth}"]
    cmd += ["pull", "--rebase", "origin", "main"]
    subprocess.run(cmd, cwd=ROOT, check=True)
    cmd[-2:] = ["push", "origin", "main"]
    subprocess.run(cmd, cwd=ROOT, check=True)
    log("已推送 assets/backup_nodes.txt")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--input", help="候选文件（默认从远程 main/assets/candidates.txt 拉取）")
    ap.add_argument("--dry-run", action="store_true", help="只打印结果，不写 backup_nodes.txt")
    ap.add_argument("--build", action="store_true", help="更新后重新构建 APK 并复制到 /sdcard/Download/DSH-Go")
    ap.add_argument("--push", action="store_true", help="提交并推送 backup_nodes.txt 到 main")
    args = ap.parse_args()

    os.chdir(ROOT)
    lines = fetch_candidates(args.input)
    if not lines:
        raise SystemExit("没有候选节点")
    xray = find_or_install_xray()
    ensure_classes()
    os.environ["XRAY_BIN"] = xray
    spec = importlib.util.spec_from_file_location("nova_cron", ROOT / "cron/update_nodes.py")
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)

    log("解析配置 …")
    configs = m.java_speed_configs(lines)
    for c in configs:
        c["protocol"] = c["raw"].split("://", 1)[0].lower()
    log(f"支持协议：{len(configs)} 个，TCP 预检 …")
    with concurrent.futures.ThreadPoolExecutor(max_workers=64) as ex:
        opened = [x for x in ex.map(m.tcp_open, configs) if x]
    log(f"TCP 可连：{len(opened)} 个，手机本地真实测速（会启动多个临时 Xray 进程）…")
    results = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=12) as ex:
        for item in ex.map(m.real_test, opened):
            if item["ms"] >= 0:
                results.append(item)
                log(f"OK {item['ms']}ms  {item['raw'].split('://', 1)[0]}  {item['name'][:36]}")
    if not results:
        raise SystemExit("手机网络下没有可用节点，未修改 backup_nodes.txt")
    picked = pick_top9(results)
    log(f"\n可用 {len(results)} 个，选出最快 {len(picked)} 个：")
    for i, item in enumerate(picked, 1):
        log(f"{i}. {item['ms']}ms  {item['raw'].split('://', 1)[0]}  {item['name'][:40]}  {item['host']}:{item['port']}")
    if args.dry_run:
        log("\n--dry-run：未写入文件")
        return
    dest = ROOT / "assets/backup_nodes.txt"
    old = dest.read_text(encoding="utf-8") if dest.exists() else ""
    if old.strip() == "\n".join(x["raw"].strip() for x in picked):
        log("backup_nodes.txt 内容未变化")
    else:
        dest.write_text("\n".join(x["raw"].strip() for x in picked) + "\n", encoding="utf-8")
        log(f"已更新 {dest}")
    if args.build:
        build_apk()
    if args.push:
        import time
        push_file(f"chore: update backup nodes {time.strftime('%Y-%m-%d')}")


if __name__ == "__main__":
    main()
