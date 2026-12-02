"""A minimal Minecraft remote console (RCON) client, for running a server without Docker."""

import socket
import struct

LOGIN = 3
COMMAND = 2


class Rcon:
    def __init__(self, host: str = "127.0.0.1", port: int = 25575, password: str = "bench", timeout: float = 600):
        self.sock = socket.create_connection((host, port), timeout=timeout)
        self.next_id = 0
        if self._send(LOGIN, password)[0] == -1:
            raise PermissionError("RCON password refused")

    def run(self, command: str) -> str:
        return self._send(COMMAND, command)[1]

    def close(self) -> None:
        self.sock.close()

    def _send(self, kind: int, body: str) -> tuple[int, str]:
        self.next_id += 1
        payload = struct.pack("<ii", self.next_id, kind) + body.encode("utf-8") + b"\x00\x00"
        self.sock.sendall(struct.pack("<i", len(payload)) + payload)
        size = struct.unpack("<i", self._read(4))[0]
        reply_id, _ = struct.unpack("<ii", self._read(8))
        text = self._read(size - 8)[:-2].decode("utf-8", "replace")
        return reply_id, text

    def _read(self, n: int) -> bytes:
        data = b""
        while len(data) < n:
            chunk = self.sock.recv(n - len(data))
            if not chunk:
                raise ConnectionError("RCON connection closed")
            data += chunk
        return data
