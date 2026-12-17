from email import policy
from email.parser import BytesParser
from socketserver import StreamRequestHandler, ThreadingTCPServer
from threading import Thread


class FixtureServer(ThreadingTCPServer):
    daemon_threads = True

    def __init__(self, handler):
        super().__init__(("127.0.0.1", 0), handler)
        self.messages = []

    @property
    def port(self):
        return self.server_address[1]

    def __enter__(self):
        Thread(target=self.serve_forever, daemon=True).start()
        return self

    def __exit__(self, *exception):
        self.shutdown()
        self.server_close()


class ProbeFixture(StreamRequestHandler):
    def handle(self):
        self.connection.settimeout(8)
        if self.rfile.read(3) != bytes([5, 1, 0]):
            return
        self.wfile.write(bytes([5, 0]))
        # Answer only the known synthetic destination inside this loopback connection.
        if self.rfile.read(10) != bytes([5, 1, 0, 1, 8, 8, 8, 8, 0, 80]):
            return
        self.wfile.write(bytes([5, 0, 0, 1, 0, 0, 0, 0, 0, 0]))
        start_line = self.rfile.readline(4096).split()
        if len(start_line) != 3 or start_line[0] != b"GET":
            return
        while self.rfile.readline(8192) not in (b"\r\n", b""):
            pass
        status = {b"/down": b"503 Service Unavailable", b"/up": b"204 No Content"}.get(start_line[1])
        if status:
            self.wfile.write(b"HTTP/1.1 " + status + b"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")


class SmtpFixture(StreamRequestHandler):
    def handle(self):
        self.connection.settimeout(10)
        self.wfile.write(b"220 localhost test SMTP\r\n")
        self.commands()

    def commands(self):
        recipient = None
        while line := self.rfile.readline(8192):
            command = line.upper()
            if command.startswith((b"EHLO ", b"HELO ", b"MAIL FROM:")):
                self.wfile.write(b"250 OK\r\n")
            elif command.startswith(b"RCPT TO:"):
                candidate = line.split(b":", 1)[1].strip().strip(b"<>").decode("ascii")
                recipient = candidate if candidate.endswith("@example.test") else None
                self.wfile.write(b"250 OK\r\n" if recipient else b"550 Fixture recipients only\r\n")
            elif command == b"DATA\r\n" and recipient:
                self.wfile.write(b"354 End with a dot\r\n")
                data = bytearray()
                while (part := self.rfile.readline(8192)) not in (b".\r\n", b""):
                    data.extend(part[1:] if part.startswith(b"..") else part)
                    if len(data) > 65536:
                        return
                if not part:
                    return
                message = BytesParser(policy=policy.default).parsebytes(data)
                bodies = {part.get_content_type(): part.get_content() for part in message.walk()
                          if part.get_content_type() in ("text/plain", "text/html")}
                self.server.messages.append({"recipient": recipient, "subject": str(message["Subject"]),
                                             "messageId": str(message["Message-ID"]), "bodies": bodies})
                recipient = None
                self.wfile.write(b"250 Accepted by the local fixture\r\n")
            elif command == b"QUIT\r\n":
                self.wfile.write(b"221 Bye\r\n")
                return
            else:
                self.wfile.write(b"503 Unsupported sequence\r\n")
