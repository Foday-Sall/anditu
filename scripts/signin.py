"""Signs in to one website and saves the signed-in browser session. Anditu runs this, never Claude.

In:  one JSON line {url, email, password, file}, then {code} if it was asked for.
Out: {"status": "code"} to ask for a one-time code, then one last line:
     in, refused (the page said so), stayed (it said nothing), captcha, no-form, elsewhere, no-code or unreachable.
It prints nothing else: a browser error can hold the password.
"""
import json
import logging
import os
import re
import sys
import time
from urllib.parse import urlsplit

from scrapling.fetchers import StealthySession
from tld import get_tld

logging.disable(logging.CRITICAL)

LOGIN_WORDS = re.compile(r"^\s*(log ?in|log ?on|sign ?in|member login|my account|connexion|se connecter)\b.{0,20}$", re.I)
PASSWORD = "input[type=password]:not([autocomplete=new-password])"
USER = ", ".join([
    "input[type=email]", "input[autocomplete~=username]", "input[autocomplete~=email]",
    "input[name*=user i]", "input[name*=email i]", "input[name*=login i]", "input[id*=user i]", "input[id*=email i]",
    "input[id*=login i]", "input[name*=phone i]", "input[type=tel]",
])
# only for a box beside a password: on its own it is more likely a search box
ANY_TEXT = "input[type=text], input:not([type])"
CODE = ", ".join([
    "input[autocomplete=one-time-code]", "input[name*=otp i]", "input[id*=otp i]", "input[name*='2fa' i]", "input[name*=mfa i]",
    "input[name*=verif i]", "input[id*=verif i]", "input[name=code]", "input[id=code]", "input[name=pin]", "input[placeholder*=code i]",
])
# what a website says when it turns a sign-in down. Only the verdict leaves this script, never the page's text
WRONG = re.compile(r"invalid|incorrect|wrong|do(es)?( not|n't) match|not found|no account|not recogni|fail|too many|locked|disabled|credentials", re.I)
SEND_WORDS = re.compile(r"^\s*(log ?in|log ?on|sign ?in|continue|next|submit)\b.{0,20}$", re.I)
NOT_A_CODE = re.compile(r"zip|post|promo|coupon|country|area|referral|discount|search", re.I)
CAPTCHA = "iframe[src*='recaptcha/api2/anchor'], iframe[src*='recaptcha/enterprise/anchor'], iframe[src*='hcaptcha.com'], iframe[src*='challenges.cloudflare.com']"


def say(status, **more):
    print(json.dumps({"status": status, **more}), flush=True)


def site(url):
    """The part of an address one owner registers: school.gm for www.school.gm, but me.github.io for itself."""
    parts = urlsplit(url)
    if parts.hostname in ("127.0.0.1", "localhost"):
        return parts.netloc
    if parts.scheme != "https":
        return None
    found = get_tld(url, as_object=True, fail_silently=True, search_private=True)
    return found.fld if found else parts.hostname


def first(page, selector):
    """The first box on the page that a person could see and type in."""
    try:
        for box in page.locator(selector).all()[:20]:
            if box.is_visible() and box.is_editable():
                return box
    except Exception:
        pass  # the page is changing under us, the caller looks again
    return None


def settle(page, seconds=8):
    try:
        page.wait_for_load_state("networkidle", timeout=seconds * 1000)
    except Exception:
        pass


def wait_for(look, seconds):
    end = time.time() + seconds
    while time.time() < end:
        found = look()
        if found:
            return found
        time.sleep(0.4)
    return None


def user_box(page, with_password):
    return first(page, USER) or (first(page, ANY_TEXT) if with_password else None)


def code_box(page):
    box = first(page, CODE)
    if box and not NOT_A_CODE.search(" ".join(box.get_attribute(a) or "" for a in ("name", "id", "placeholder"))):
        return box
    return None


def open_form(page):
    """The address may be the front page: follow its own sign-in link once."""
    form = lambda: first(page, PASSWORD) or user_box(page, False)
    if wait_for(form, 4) and (first(page, PASSWORD) or not link(page)):
        return True
    if link(page):
        link(page).click()
        settle(page)
        return bool(wait_for(form, 8))
    return bool(form())


def link(page):
    for role in ("link", "button"):
        for found in page.get_by_role(role, name=LOGIN_WORDS).all()[:10]:
            if found.is_visible():
                return found
    return None


def send_button(form):
    """The button that sends this form, not one that shows the password or signs in with another company."""
    for found in (form.get_by_role("button", name=SEND_WORDS), form.locator("button[type=submit], input[type=submit]")):
        for button in found.all()[:5]:
            if button.is_visible() and button.is_enabled():
                return button
    return None


def submit(page, box):
    """Sends the form once: by its button, as a person would, or with Enter when it has none."""
    form = box.locator("xpath=ancestor::form[1]")
    button = send_button(form) if form.count() else None
    if button:
        button.click()
        time.sleep(1.5)
        return
    before = page.url
    box.press("Enter")
    time.sleep(1.5)
    # boxes outside a form often ignore Enter
    if page.url == before and box.count() and box.is_visible():
        after = box.locator("xpath=following::button")
        if after.count() and after.first.is_visible() and after.first.is_enabled():
            after.first.click()


def lines(page):
    try:
        return {line.strip() for line in page.inner_text("body").splitlines() if line.strip()}
    except Exception:
        return set()  # the page is changing under us


def why_not(page, before):
    """The form is still there: did the website say no, or nothing at all?"""
    if captcha(page):
        return "captcha"
    return "refused" if any(WRONG.search(line) for line in lines(page) - before) else "stayed"


def outcome(page, before):
    """Waits until the sign-in form is gone for good, a code is asked for, or neither happens."""
    gone = 0
    end = time.time() + 30
    while time.time() < end:
        if first(page, PASSWORD):
            gone = 0
        elif code_box(page):
            return "code"
        else:
            gone += 1
            if gone >= 6:
                return "in"
        time.sleep(0.5)
    return why_not(page, before)


def captcha(page):
    return any(f.is_visible() for f in page.locator(CAPTCHA).all()[:5])


def sign_in(page, job, had_session):
    settle(page)
    if not open_form(page):
        return "captcha" if captcha(page) else "in" if had_session else "no-form"
    ours = lambda: site(page.url) is not None and site(page.url) == site(job["url"])
    if not ours():
        return "elsewhere"
    user = user_box(page, bool(first(page, PASSWORD)))
    # what the page already said before anything was sent is not the website's answer
    before = lines(page)
    if user:
        user.fill(job["email"])
    if not first(page, PASSWORD):
        submit(page, user)
        if not wait_for(lambda: first(page, PASSWORD) or code_box(page), 15):
            return "elsewhere" if not ours() else why_not(page, before)
    # checked again right before the password: the page may have moved on
    if not ours():
        return "elsewhere"
    password = first(page, PASSWORD)
    if password:
        password.fill(job["password"])
        submit(page, password)
    result = outcome(page, before)
    if result == "code":
        say("code")
        code = json.loads(sys.stdin.readline() or "{}").get("code")
        box = code_box(page)
        if not code or not box:
            return "no-code"
        box.click()
        page.keyboard.type(code, delay=60)  # one key at a time also fills a row of single boxes
        time.sleep(1)
        if code_box(page):
            page.keyboard.press("Enter")
        settle(page)
        gone = wait_for(lambda: not code_box(page) and not first(page, PASSWORD), 15)
        return "in" if gone else "refused"
    return result


def main():
    job = json.loads(sys.stdin.readline())
    end = {"status": "unreachable"}

    def act(page):
        end["status"] = "stopped"
        result = sign_in(page, job, had_session)
        if result == "in":
            session.save_state(job["file"])
            os.chmod(saved, 0o600)
            end["host"] = urlsplit(page.url).hostname if site(page.url) else ""
        end["status"] = result

    saved = os.path.join(os.environ["SCRAPLING_STATE_DIR"], job["file"])
    had_session = os.path.exists(saved)
    os.umask(0o077)
    try:
        # one try only: a second one would type the password twice
        with StealthySession(headless=True, solve_cloudflare=True, timeout=60000, retries=1) as session:
            if had_session:
                session.load_state(job["file"])
            session.fetch(job["url"], page_action=act)
    except Exception:
        pass  # the status already says how far it came
    say(**end)


if __name__ == "__main__":
    main()
