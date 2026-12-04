"""Talks to a server's RCON port directly, for labs that do not run in Docker.

The wire format is Valve's Source RCON: little-endian length, id and type,
then a NUL-terminated body and one more NUL.
"""

from __future__ import annotations

import socket
import struct
import threading

LOGIN = 3
COMMAND = 2


class RconError(RuntimeError):
    pass


class Rcon:
    """One connection, shared by threads one command at a time. Reconnects after a failure."""

    def __init__(self, host: str, port: int, password: str, timeout: float = 30) -> None:
        self.host = host
        self.port = port
        self.password = password
        self.timeout = timeout
        self.sock: socket.socket | None = None
        self.lock = threading.Lock()
        self.next_id = 1

    @classmethod
    def parse(cls, spec: str) -> Rcon:
        """From host:port:password, as LAB_RCON holds it."""
        host, port, password = spec.split(":", 2)
        return cls(host, int(port), password)

    def command(self, text: str) -> str:
        with self.lock:
            for tries_left in (1, 0):
                try:
                    if self.sock is None:
                        self._connect()
                    return self._send(COMMAND, text)
                except OSError as error:
                    self._close()
                    if not tries_left:
                        raise RconError(f"rcon {self.host}:{self.port}: {error}") from error
        raise AssertionError("unreachable")

    def _connect(self) -> None:
        self.sock = socket.create_connection((self.host, self.port), timeout=self.timeout)
        self._send(LOGIN, self.password)

    def _close(self) -> None:
        if self.sock is not None:
            self.sock.close()
            self.sock = None

    def _send(self, kind: int, body: str) -> str:
        assert self.sock is not None
        request = self.next_id
        self.next_id += 1
        payload = struct.pack("<ii", request, kind) + body.encode() + b"\0\0"
        self.sock.sendall(struct.pack("<i", len(payload)) + payload)
        answer, body_text = self._read()
        if answer == -1:
            raise RconError("rcon password refused")
        return body_text

    def _read(self) -> tuple[int, str]:
        length = struct.unpack("<i", self._exactly(4))[0]
        packet = self._exactly(length)
        answer = struct.unpack("<i", packet[:4])[0]
        return answer, packet[8:-2].decode("utf-8", "replace")

    def _exactly(self, size: int) -> bytes:
        assert self.sock is not None
        data = b""
        while len(data) < size:
            chunk = self.sock.recv(size - len(data))
            if not chunk:
                raise OSError("connection closed")
            data += chunk
        return data
