"""Serves the files of a folder with ranges, slowly at times, and now and then breaks a connection off. Prints its port."""
import os
import random
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def do_GET(self):
        with open(os.path.join(sys.argv[1], os.path.basename(self.path)), "rb") as file:
            data = file.read()
        first, last = self.headers["Range"].removeprefix("bytes=").split("-")
        first, last = int(first), min(int(last or len(data)), len(data) - 1)
        self.send_response(206)
        self.send_header("Content-Type", "audio/flac")
        self.send_header("Content-Range", f"bytes {first}-{last}/{len(data)}")
        self.send_header("Content-Length", str(last - first + 1))
        self.end_headers()
        is_slow = random.random() < 0.3
        for at in range(first, last + 1, 16384):
            if random.random() < 0.02:
                self.close_connection = True
                return
            self.wfile.write(data[at:min(at + 16384, last + 1)])
            if is_slow:
                time.sleep(0.02)

    def handle_one_request(self):
        try:
            super().handle_one_request()
        except (ConnectionError, TimeoutError):
            self.close_connection = True

    def log_message(self, *_):
        pass


server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
print(server.server_port, flush=True)
server.serve_forever()
