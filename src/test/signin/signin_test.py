"""Tests scripts/signin.py against pretend websites in a real browser: reader/bin/python src/test/signin/signin_test.py"""
import json
import os
import subprocess
import sys
import tempfile
import threading
from concurrent.futures import ThreadPoolExecutor
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit

STATE = tempfile.mkdtemp()
os.environ["SCRAPLING_STATE_DIR"] = STATE
SCRIPT = os.path.join(os.path.dirname(__file__), "../../../scripts/signin.py")
EMAIL, PASSWORD = "me@example.com", "S3cret-pass!"

FORM = '<form method=post action="{0}"><input name=email type=email><input name=password type=password><button>Go</button></form>'
PAGES = {
    "/plain": FORM.format("/in"),
    "/front": '<h1>Welcome</h1><input name=q placeholder=Search><a href="/plain">Log in</a>',
    "/signup": '<form method=post action=/wrong><input name=email><input type=password autocomplete=new-password></form><a href=/plain>Sign in</a>',
    "/steps": '<form method=post action=/step2><input type=email name=identifier><button>Next</button></form>',
    "/script": """<div id=a><input id=username><input id=p type=password><button onclick="fetch('/in',{method:'POST',body:new URLSearchParams({email:username.value,password:p.value})}).then(()=>a.innerHTML='hello')">Go</button></div>""",
    "/2fa": FORM.format("/in2fa"),
    "/code": '<form method=post action=/checkcode>' + "".join(f'<input autocomplete=one-time-code name=c{i} maxlength=1 oninput="this.nextElementSibling&&this.nextElementSibling.focus()">' for i in range(6)) + "<button>Verify</button></form>",
    "/none": "<h1>Just a blog</h1>",
    "/silent": FORM.format("/quiet"),
}


class Site(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def page(self, body, status=200, **headers):
        self.send_response(status)
        self.send_header("Content-Type", "text/html")
        for k, v in headers.items():
            self.send_header(k.replace("_", "-"), v)
        self.end_headers()
        self.wfile.write(("<!doctype html><title>t</title>" + body).encode())

    def do_GET(self):
        path = urlsplit(self.path).path
        if path == "/account":
            ok = "sid=ok" in (self.headers.get("Cookie") or "")
            return self.page("Results: 9 credits") if ok else self.page("", 302, Location="/plain")
        if path == "/other":
            return self.page("", 302, Location=f"http://localhost:{self.server.server_port}/plain")
        self.page(PAGES.get(path, ""), 200 if path in PAGES else 404)

    def do_POST(self):
        form = parse_qs(self.rfile.read(int(self.headers["Content-Length"])).decode())
        self.server.posts.append(self.path)
        good = form.get("password") == [PASSWORD] and form.get("email", [EMAIL]) == [EMAIL]
        if self.path == "/quiet":
            return self.page(PAGES["/silent"])
        if self.path == "/step2":
            return self.page('<form method=post action=/in><input type=password name=password><button>Sign in</button></form>')
        if self.path == "/in2fa" and good:
            return self.page("", 302, Location="/code")
        if self.path == "/checkcode":
            good = "".join(form.get(f"c{i}", [""])[0] for i in range(6)) == "123456"
        if good:
            return self.page("", 302, Location="/account", Set_Cookie="sid=ok; Path=/; Max-Age=9999")
        self.page("Wrong." + PAGES["/plain"])


def serve():
    s = ThreadingHTTPServer(("127.0.0.1", 0), Site)
    s.posts = []
    threading.Thread(target=s.serve_forever, daemon=True).start()
    return s


def run(number, path, password=PASSWORD, code="123456"):
    """One browser, its own website and its own saved file, so cases can run side by side."""
    web = serve()
    file = f"login-{number}.json"
    p = subprocess.Popen([sys.executable, SCRIPT], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
    p.stdin.write(json.dumps({"url": f"http://127.0.0.1:{web.server_port}{path}", "email": EMAIL, "password": password, "file": file}) + "\n")
    p.stdin.flush()
    said = []
    for line in p.stdout:
        said.append(json.loads(line))
        if said[-1]["status"] != "code":
            break
        p.stdin.write(json.dumps({"code": code}) + "\n")
        p.stdin.flush()
    rest = p.communicate()
    assert password not in str(said) + rest[0] + rest[1], "the password was printed"
    return [s["status"] for s in said], web.posts, os.path.exists(os.path.join(STATE, file))


# name, what to run, statuses, addresses that got a form, session saved
CASES = [
    ("one form", dict(path="/plain"), ["in"], ["/in"], True),
    ("front page with a sign-in link", dict(path="/front"), ["in"], ["/in"], True),
    ("sign-up form is left alone", dict(path="/signup"), ["in"], ["/in"], True),
    ("email first, then password", dict(path="/steps"), ["in"], ["/step2", "/in"], True),
    ("a form made by a script", dict(path="/script"), ["in"], ["/in"], True),
    ("a wrong password, tried once", dict(path="/plain", password="Wr0ng-pass!"), ["refused"], ["/in"], False),
    ("no answer either way, tried once", dict(path="/silent"), ["stayed"], ["/quiet"], False),
    ("a code", dict(path="/2fa"), ["code", "in"], ["/in2fa", "/checkcode"], True),
    ("a wrong code", dict(path="/2fa", code="999999"), ["code", "refused"], ["/in2fa", "/checkcode"], False),
    ("no code given", dict(path="/2fa", code=""), ["code", "no-code"], ["/in2fa"], False),
    ("no form there", dict(path="/none"), ["no-form"], [], False),
    ("sent to another website, nothing typed", dict(path="/other"), ["elsewhere"], [], False),
]


def main():
    failed = 0
    with ThreadPoolExecutor(3) as pool:
        for (name, how, *want), job in [(c, pool.submit(run, i, **c[1])) for i, c in enumerate(CASES)]:
            got = list(job.result())
            failed += got != want
            print("ok  " if got == want else "FAIL", name, "" if got == want else got)

    # the session one browser saved opens the account in another, with nothing typed again
    from scrapling.fetchers import StealthySession

    assert os.stat(f"{STATE}/login-0.json").st_mode & 0o777 == 0o600
    with StealthySession(headless=True) as s:
        s.load_state("login-0.json")
        opened = "9 credits" in s.fetch(f"http://127.0.0.1:{serve().server_port}/account").get_all_text()
    again = run(0, "/account")
    print("ok  " if opened and again == (["in"], [], True) else "FAIL", "the saved session works later", opened, again)
    return failed + (not opened) + (again != (["in"], [], True))


if __name__ == "__main__":
    sys.exit(main())
