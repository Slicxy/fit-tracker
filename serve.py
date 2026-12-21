# Local dev server: python serve.py  ->  http://127.0.0.1:8765/
import http.server, mimetypes
mimetypes.add_type("text/javascript", ".js")
mimetypes.add_type("application/manifest+json", ".webmanifest")
http.server.test(HandlerClass=http.server.SimpleHTTPRequestHandler, port=8765, bind="127.0.0.1")
