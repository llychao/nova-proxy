"""Integration check against a local Xray binary. No external services or downloads."""
import http.server
import json
import socket
import struct
import subprocess
import sys
import tempfile
import threading
import time
from pathlib import Path


def verify(xray, java, classes):
    generator = subprocess.Popen(
        [java, "-cp", classes, "com.dsh.novaproxy.ghaccel.GithubDnsTest", "serve"],
        stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)
    process = None
    dns = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    dns.bind(("127.0.0.1", 0))
    seen = []
    class Handler(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            seen.append(self.headers["Host"])
            self.send_response(204)
            self.end_headers()
        def log_message(self, *args):
            pass
    server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()

    def respond():
        while True:
            try:
                query, client = dns.recvfrom(4096)
                # Our generated queries contain an uncompressed question name.
                end = query.index(b"\0", 12) + 5
                qtype = struct.unpack("!H", query[end-4:end-2])[0]
                answer = b"\xc0\x0c" + struct.pack("!HHIH", 1, 1, 1, 4) + socket.inet_aton("127.0.0.1")
                response = query[:2] + struct.pack("!5H", 0x8180, 1, int(qtype == 1), 0, 0)
                response += query[12:end] + (answer if qtype == 1 else b"")
                dns.sendto(response, client)
            except OSError:
                return
    threading.Thread(target=respond, daemon=True).start()
    try:
        config = json.loads(generator.stdout.readline())
        sniffing = config["inbounds"][0]["sniffing"]
        assert sniffing["routeOnly"] is False
        with socket.socket() as reserve:
            reserve.bind(("127.0.0.1", 0))
            port = reserve.getsockname()[1]
        config["inbounds"] = [dict(tag="tun", protocol="socks", listen="127.0.0.1",
                                  port=port, settings=dict(auth="noauth"), sniffing=sniffing)]
        config["dns"]["servers"][0]["port"] = dns.getsockname()[1]
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder, "config.json")
            path.write_text(json.dumps(config))
            with open(Path(folder, "xray.log"), "w+") as log:
                process = subprocess.Popen([xray, "run", "-c", str(path)], stdout=log, stderr=log)
                def read_exact(sock, count):
                    out = b""
                    while len(out) < count:
                        part = sock.recv(count - len(out))
                        if not part:
                            raise AssertionError("Unexpected connection close")
                        out += part
                    return out
                for host in ("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"):
                    deadline = time.monotonic() + 4
                    while True:
                        try:
                            client = socket.create_connection(("127.0.0.1", port), timeout=2)
                            break
                        except ConnectionRefusedError:
                            if time.monotonic() >= deadline:
                                log.seek(0)
                                raise AssertionError(log.read())
                            time.sleep(.05)
                    with client:
                        client.sendall(b"\x05\x01\x00")
                        assert read_exact(client, 2) == b"\x05\x00"
                        # Simulate a cached destination that has no HTTP listener.
                        client.sendall(b"\x05\x01\x00\x01" + socket.inet_aton("127.0.0.2")
                                       + struct.pack("!H", server.server_port))
                        assert read_exact(client, 10)[1] == 0
                        client.sendall(("GET /asset HTTP/1.1\r\nHost: " + host +
                                        "\r\nConnection: close\r\n\r\n").encode())
                        response = client.recv(1024)
                        assert b"204" in response, response
                assert len(seen) == 3, seen
                print("PASS: cached IP replaced using preferred DNS for homepage and download domains")
    finally:
        if process:
            process.terminate()
            process.wait(timeout=5)
        generator.stdin.close()
        generator.wait(timeout=5)
        dns.close()
        server.shutdown()
        server.server_close()


if __name__ == "__main__":
    verify(*sys.argv[1:])
