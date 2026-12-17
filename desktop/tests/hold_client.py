"""Hold a phone-like session open for UI/manual verification.

Binds the client end of the symmetric UDP protocol on 127.0.0.2, performs
discovery, requests a stream and then keeps it alive while reporting clean
stats. Useful when capturing screenshots or listening to the real output.

    python tests/hold_client.py 12346
"""

import socket
import struct
import sys
import time

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 12345
CLIENT_IP = "127.0.0.2"
SERVER_IP = "127.0.0.1"


def main() -> int:
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    sock.bind((CLIENT_IP, PORT))
    sock.settimeout(0.5)

    sock.sendto(b"AS2P_DISCOVER", (SERVER_IP, PORT))
    deadline = time.time() + 3
    while time.time() < deadline:
        try:
            data, _ = sock.recvfrom(2048)
            if data.startswith(b"AS2P_OFFER"):
                print("connected", flush=True)
                break
        except socket.timeout:
            pass
    else:
        print("no offer", flush=True)
        return 1

    sock.sendto(
        b"AS2P_CONFIG" + struct.pack("<iB", 160000, 8),
        (SERVER_IP, PORT),
    )

    started = time.time()
    last_keepalive = 0.0
    packets = 0
    while time.time() - started < 600:
        now = time.time()
        if now - last_keepalive > 1.0:
            last_keepalive = now
            sock.sendto(b"AS2P_ALIVE", (SERVER_IP, PORT))
            # zero loss, 40 ms buffered: clean dashboard
            sock.sendto(
                b"AS2P_STATS" + struct.pack("<5I", 60, 40, 0, 0, 0),
                (SERVER_IP, PORT),
            )
        try:
            data, _ = sock.recvfrom(4096)
            if data.startswith(b"AS2P_AUDIO"):
                packets += 1
                if packets % 500 == 0:
                    print(f"packets={packets}", flush=True)
        except socket.timeout:
            pass
        except KeyboardInterrupt:
            break

    sock.close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
