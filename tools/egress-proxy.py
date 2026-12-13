#!/usr/bin/env python3
"""Host-mode egress gateway: HTTP CONNECT proxy with a host allowlist.

    python3 tools/egress-proxy.py --port 3128 --allow example.com

This is the *host process* shape from ADR-0009: on native Linux (and inside WSL2, which is the same
kernel) a container on an --internal network reaches the host as an on-link address, so the gateway can
be a plain process instead of a container.

Scope, stated honestly: host+port filtering only. It decides where a connection goes, not what it
contains. That is phase 1.
"""
import argparse
import socket
import select
import sys
import threading
import time


def log(line: str) -> None:
    print(f"{time.strftime('%Y-%m-%dT%H:%M:%SZ', time.gmtime())} {line}", flush=True)


class Gateway:
    def __init__(self, allow: list[str]):
        self.allow = allow

    def allowed(self, host: str) -> bool:
        host = (host or "").lower()
        for pattern in self.allow:
            if host == pattern or (pattern.startswith("*.") and host.endswith(pattern[1:])):
                return True
        return False

    def handle(self, conn: socket.socket, addr) -> None:
        conn.settimeout(20)
        try:
            head = b""
            while b"\r\n\r\n" not in head and len(head) < 8192:
                chunk = conn.recv(4096)
                if not chunk:
                    return
                head += chunk
            line = head.split(b"\r\n", 1)[0].decode("latin-1", "replace")
            parts = line.split()
            if len(parts) < 2:
                conn.sendall(b"HTTP/1.1 400 Bad Request\r\n\r\n")
                return
            method, target = parts[0].upper(), parts[1]
            if method == "CONNECT":
                host, _, port = target.partition(":")
                port = port or "443"
                if not self.allowed(host):
                    log(f"DENY CONNECT {host}:{port}")
                    conn.sendall(b"HTTP/1.1 403 Forbidden\r\nContent-Type: text/plain\r\n\r\nblocked by policy\n")
                    return
                log(f"ALLOW CONNECT {host}:{port}")
                upstream = socket.create_connection((host, int(port)), timeout=15)
                conn.sendall(b"HTTP/1.1 200 Connection Established\r\n\r\n")
                rest = head.split(b"\r\n\r\n", 1)[1]
                if rest:
                    upstream.sendall(rest)
                self.pump(conn, upstream)
            else:
                log(f"DENY {method} non-CONNECT (phase 1 is CONNECT-only)")
                conn.sendall(b"HTTP/1.1 405 Method Not Allowed\r\n\r\nphase 1 is CONNECT-only\n")
        except Exception as exc:  # noqa: BLE001 - the gateway must not die on one bad client
            log(f"ERROR {exc.__class__.__name__}: {exc}")
        finally:
            try:
                conn.close()
            except OSError:
                pass

    @staticmethod
    def pump(a: socket.socket, b: socket.socket) -> None:
        try:
            while True:
                readable, _, _ = select.select([a, b], [], [], 60)
                if not readable:
                    break
                for sock in readable:
                    data = sock.recv(65536)
                    if not data:
                        return
                    (b if sock is a else a).sendall(data)
        except OSError:
            pass
        finally:
            for sock in (a, b):
                try:
                    sock.close()
                except OSError:
                    pass


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=3128)
    parser.add_argument("--allow", default="", help="comma-separated hosts, *.example.com allowed")
    parser.add_argument("--bind", default="0.0.0.0")
    args = parser.parse_args()

    allow = [h.strip() for h in args.allow.split(",") if h.strip()]
    gateway = Gateway(allow)
    server = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    server.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    server.bind((args.bind, args.port))
    server.listen(64)
    log(f"egress gateway (host mode) on {args.bind}:{args.port} allow={allow}")
    while True:
        conn, addr = server.accept()
        threading.Thread(target=gateway.handle, args=(conn, addr), daemon=True).start()


if __name__ == "__main__":
    sys.exit(main() or 0)
