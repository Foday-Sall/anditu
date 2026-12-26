<div align="center">

<img src="docs/anditu.svg" width="120" alt="">

# Anditu

**Your own AI agent, on your own server.**<br>
Text it on WhatsApp or Telegram. It does the work and remembers everything.

[![Tests](https://github.com/Foday-Sall/anditu/actions/workflows/ci.yml/badge.svg)](https://github.com/Foday-Sall/anditu/actions/workflows/ci.yml)

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/anditu-dark.png">
  <img src="docs/anditu-light.png" width="860" alt="The Anditu dashboard, with sample data">
</picture>

</div>

## Watch the demo

<div align="center">
<a href="https://github.com/Foday-Sall/anditu/raw/main/docs/demo.mp4"><img src="docs/demo.jpg" width="270" alt="Play the Anditu demo"></a><br>
2 minutes 44 seconds: install, connect, and what it can do. Names and chats are made up.
</div>

## What it does

- **Works:** installs things, edits files, runs commands, searches the web.
- **Asks first:** every change waits for your "yes".
- **Remembers:** one searchable memory for WhatsApp and Telegram.
- **Takes photos, PDF and Word files and voice notes,** and sends files back. People on your list can send photos too.
- **Answers your contacts,** only the ones you add, the way you tell it.
- **Works later:** "Text Gran happy birthday on Friday at 9."

*Anditu* comes from a Fula word meaning "to remember".

## Tech stack

<img src="docs/stack/claude-code.svg" width="28" height="28" align="center" alt=""> &nbsp;**Claude Code CLI**<br>The brain. It runs on your server and does all the work you text it

<img src="docs/stack/openjdk.svg" width="28" height="28" align="center" alt=""> &nbsp;**Java 21**<br>The language

<img src="docs/stack/springboot.svg" width="28" height="28" align="center" alt=""> &nbsp;**Spring Boot 3**<br>The app that runs all day

<img src="docs/stack/sqlite.svg" width="28" height="28" align="center" alt=""> &nbsp;**SQLite**<br>Memory, search and tasks in one file

<img src="docs/stack/whatsapp.svg" width="28" height="28" align="center" alt=""> &nbsp;**WhatsApp**<br>Through [GOWA](https://github.com/aldinokemal/go-whatsapp-web-multidevice)

<img src="docs/stack/telegram.svg" width="28" height="28" align="center" alt=""> &nbsp;**Telegram**<br>Through a bot you own

<img src="docs/stack/docker.svg" width="28" height="28" align="center" alt=""> &nbsp;**Docker**<br>Runs the WhatsApp bridge

<img src="docs/stack/javascript.svg" width="28" height="28" align="center" alt=""> &nbsp;**HTML, CSS, JavaScript**<br>The dashboard, with no framework

<img src="docs/stack/python.svg" width="28" height="28" align="center" alt=""> &nbsp;**Python + Whisper**<br>Turns voice notes into text (optional)

<img src="docs/stack/githubactions.svg" width="28" height="28" align="center" alt=""> &nbsp;**GitHub Actions**<br>Tests every change and builds the app

## Install

**You need:** Ubuntu 24.04 (4 GB memory, or 2 GB with little browsing; 10 GB disk), a `sudo` user such as `ubuntu` (not `root`), a Claude account, and a spare WhatsApp SIM or a [Telegram bot](https://t.me/BotFather). No domain, no Cloudflare account, only port 22 open.

**1. Log in to the server** from the terminal on your own computer. Add `-i your-key.pem` only if your provider gave you a key file; otherwise it asks for your password.

```bash
ssh ubuntu@YOUR_SERVER_IP
```

**2. Install,** then save the password it shows:

```bash
curl -fsSL https://raw.githubusercontent.com/Foday-Sall/anditu/main/scripts/install.sh | bash
```

**3. Sign in to Claude** with your Pro or Max plan, then type `/exit`. Do this in the same SSH terminal: the web console on your provider's website might not work for signing in.

```bash
~/.local/bin/claude
```

**4. Open the dashboard.** Run this on your computer (with `-i your-key.pem` if you use one), keep it open, and go to <http://localhost:8088>:

```bash
ssh -L 8088:127.0.0.1:8088 ubuntu@YOUR_SERVER_IP
```

**5. Under Connect:**

- **WhatsApp:** type the spare number, press **Get pairing code**, and enter it on that phone under **Linked devices → Link a device → Link with phone number**. Or for **Telegram**, paste your bot token and press **Save bot**.
- **Admins** (in the same card): on WhatsApp, type **your own** number or get a code. On Telegram, press **Add admin**, then **Start**. You are now the owner. Disconnect and remove admins here too.

**6. Send your bot `/link`.** Open the address, type your password, then the code the bot sends. No more SSH.

**Update:** run step 2 again. Your data stays.

| Problem | Fix |
|---|---|
| Forgot the password | `grep ADMIN_PASSWORD /opt/anditu/.env` |
| Telegram is silent | Open **Connect → Telegram**: it says why, or that no admin is added |
| Bot does not answer | Repeat step 3, check `sudo journalctl -u anditu -n 50` |
| Anditu is not running | `sudo systemctl restart anditu` |
| No link | Repeat step 2, or use step 4 |

> [!IMPORTANT]
> Never open port 8088 to the internet. The dashboard controls your server.

> [!NOTE]
> GOWA is not official, and WhatsApp can block a number that uses it. Do not use your main number.

## Commands

| Send | What happens |
|---|---|
| `yes` / `no` | Answers a permission question |
| `details` | Shows the exact command or change |
| Telegram buttons | **Yes**, **Always**, **No** under each question |
| `always` | Yes, and no more asking for that website or command |
| `/allowed` / `/unallow` | Lists / clears your "always" answers |
| `/cancel` | Stops the current job |
| `stop` / `start` | Pauses the job and all messages to other people |
| `/new` | Fresh chat, same memory |
| `/link` / `/link off` | Shows / closes the dashboard link |
| `/model` | Shows or switches the model |
| `/learned` / `/forget words` | Shows what it learned / removes some |
| `/dream` | Tidies memory now (`diary`, `undo`, `off`) |

## Features

- 🧠 **Learns** facts and skills, and tells you each time.
- 🌙 **Dreams** at night to tidy its memory. `/dream undo` reverses it.
- 🌐 **Browses** websites, and asks before it clicks or types.
- 🔑 **Signs in** to sites you save. Claude never gets your password.
- 👥 **Answers people** as your assistant or as you, with a prompt for each.
- 🧩 **Installs skills** from a link, after you say yes.
- 📱 **Dashboard** on your phone with `/link`, locked by a password and a code.

<details>
<summary><b>Good to know</b></summary>

- **Dreams** run around 3 am with Opus (`/dream sonnet` to change) and use some of your Claude limit. The dreaming Claude has no tools, contacts' words reach the diary only, and no message is deleted.
- **Website logins** go under **Connect → Website logins**. "I am not a robot" checks and Google or Facebook sign-in stop them. Do not save bank or money accounts.
- **People:** *My assistant* says it is your AI assistant. *Me* writes as you without bringing up AI. Both answer truthfully if someone sincerely asks whether it is a bot.
- **Skills** can steer what Anditu does, so only install ones you trust. Send `/new` afterwards.
- **Web** reading uses [Scrapling](https://github.com/D4Vinci/Scrapling), clicking uses [Camoufox](https://github.com/whit3rabbit/camoufox-mcp).
- **Dashboard link** is a free Cloudflare tunnel: no open port, a new address after a restart, no uptime promise. Your traffic passes through Cloudflare.

</details>

## Security

- **Every change needs your yes.** No answer in 2 minutes means no.
- **Contacts only chat:** no commands, files or web. Strangers get no answer.
- **Keys and passwords** are added on the dashboard, never in chat, and hidden from replies.
- **One server user:** a command you approve can reach everything, so read it first.

## Where things are

Folders under `src/main/java/gm/anditu/`; each file starts with a line saying what it does.

| Problem with | Folder |
|---|---|
| WhatsApp / Telegram | `whatsapp/` `telegram/` |
| Answers and Claude | `agent/` |
| Reply style, photos, voice, files | `chat/` |
| Yes/no, keys, secrets | `safety/` |
| Website logins | `logins/` `scripts/signin.py` |
| Web pages and clicking | `websites/` |
| People and invites | `people/` |
| Dreams / memory / reminders | `dreams/` `memory/` `tasks/` |
| Dashboard | `web/` `src/main/resources/static/` |

<details>
<summary><b>How it works inside</b></summary>

```mermaid
flowchart LR
  W[WhatsApp] --> G[GOWA] --> Q[Queue]
  T[Telegram] --> Q
  Q --> A[Anditu]
  A -->|you: all tools, asks first| C[Claude Code CLI]
  A -->|your contacts: no tools| D[Claude Code CLI]
  A <--> M[(SQLite memory)]
```

- A message is saved before work starts, so a restart loses nothing.
- A reply that WhatsApp or Telegram does not take is tried again for about two hours.
- Each chat is answered one message at a time, in the order they arrive.

</details>

<details>
<summary><b>Voice notes</b></summary>

```bash
sudo apt install -y python3-venv && python3 -m venv ~/whisper && ~/whisper/bin/pip install faster-whisper
printf '#!/bin/sh\nexec %s/whisper/bin/python /opt/anditu/scripts/transcribe.py "$1"\n' "$HOME" > ~/whisper/hear && chmod +x ~/whisper/hear
sed -i "s|^ANDITU_TRANSCRIBE=.*|ANDITU_TRANSCRIBE=$HOME/whisper/hear|" /opt/anditu/.env
sudo systemctl restart anditu
```

</details>

<details>
<summary><b>Change the code</b></summary>

`mvn verify` runs all the tests with a pretend Claude, so it costs nothing. `reader/bin/python src/test/signin/signin_test.py` tests signing in, with a real browser and pretend websites. All settings are explained in `.env.example`.

| Folder | What is in it |
|---|---|
| `src/main/java/gm/anditu` | The app, one small file per job |
| `src/main/resources/static` | The dashboard |
| `scripts` | Install, setup and voice |
| `brain` | How it talks and what it knows about you |
| `deploy` | The service that keeps it running |

</details>

<sub>Demo music: "West in Africa" by John Bartmann (CC0). Keyboard sound: Android Open Source Project (Apache 2.0).</sub>
