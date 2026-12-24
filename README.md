<div align="center">

<img src="docs/anditu.svg" width="120" alt="">

# Anditu

**Your own AI agent, on your own server.**<br>
Text it on WhatsApp or Telegram. It does the work and remembers everything.

[![Tests](https://github.com/Foday-Sall/anditu/actions/workflows/ci.yml/badge.svg)](https://github.com/Foday-Sall/anditu/actions/workflows/ci.yml)

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/dashboard-dark.png">
  <img src="docs/dashboard.png" width="860" alt="The Anditu dashboard, with sample data">
</picture>

</div>

## What it does

- **Works for you.** Installs things, edits files, runs commands and searches the web.
- **Asks first.** Every command and file change waits for your "yes" on your phone.
- **Remembers.** WhatsApp and Telegram share one memory, and you can search all of it.
- **Understands more than text.** Send photos, files and voice notes. It can send files back.
- **Answers people for you.** Only the numbers you add on the dashboard, the way you tell it to.
- **Works later.** "Text Gran happy birthday on Friday at 9."

*Anditu* comes from a Fula word meaning "to remember".

## Tech stack

| | | |
|:-:|---|---|
| <img src="docs/stack/claude.svg" width="32" alt=""> | **Claude Code** | The brain that does the work |
| <img src="docs/stack/openjdk.svg" width="32" alt=""> | **Java 21** | The language |
| <img src="docs/stack/springboot.svg" width="32" alt=""> | **Spring Boot 3** | The app that runs all day |
| <img src="docs/stack/sqlite.svg" width="32" alt=""> | **SQLite** | Memory, search and tasks in one file |
| <img src="docs/stack/whatsapp.svg" width="32" alt=""> | **WhatsApp** | Through [GOWA](https://github.com/aldinokemal/go-whatsapp-web-multidevice) |
| <img src="docs/stack/telegram.svg" width="32" alt=""> | **Telegram** | Through a bot you own |
| <img src="docs/stack/docker.svg" width="32" alt=""> | **Docker** | Runs the WhatsApp bridge |
| <img src="docs/stack/javascript.svg" width="32" alt=""> | **HTML, CSS, JavaScript** | The dashboard, with no framework |
| <img src="docs/stack/python.svg" width="32" alt=""> | **Python + Whisper** | Turns voice notes into text (optional) |
| <img src="docs/stack/githubactions.svg" width="32" alt=""> | **GitHub Actions** | Tests every change and builds the app |

## Deploy

You need an **Ubuntu 24.04** server with 2 GB of memory (4 GB is better), a **Claude** account, and a spare SIM or a Telegram bot.

**1. Install.** On the server, as your normal user:

```bash
curl -fsSL https://raw.githubusercontent.com/Foday-Sall/anditu/main/scripts/install.sh | bash
```

It shows your dashboard password. Save it.

**2. Sign in to Claude.** On the server:

```bash
~/.local/bin/claude
```

**3. Open the dashboard.** On your own computer:

```bash
ssh -L 8088:127.0.0.1:8088 ubuntu@YOUR_SERVER
```

Keep that open, go to <http://localhost:8088> and follow the three steps: WhatsApp, Telegram, Admins.

**4. Say hello** to it from your phone.

To update later, run step 1 again. Your settings and memory stay.

> [!IMPORTANT]
> Never open port 8088 to the internet. The dashboard controls your server.

## Good to know

| Send this | What happens |
|---|---|
| `yes` or `no` | Answers when it asks for permission |
| `stop` / `start` | Stops or restarts all messages to other people |
| `/new` | Starts a fresh chat, and keeps the memory |

GOWA is not an official WhatsApp app, and WhatsApp can block a number that uses it. Use a spare SIM, not your main number.

<details>
<summary><b>How it works inside</b></summary>

```mermaid
flowchart LR
  W[WhatsApp] --> G[GOWA] --> Q[Queue]
  T[Telegram] --> Q
  Q --> A[Anditu]
  A -->|you: all tools, asks first| C[Claude Code]
  A -->|your contacts: no tools| D[Claude Code]
  A <--> M[(SQLite memory)]
```

- A message is saved before work starts, so a restart loses nothing.
- Passwords, keys and your own numbers are removed from its replies.
- Strangers get no answer. You are told that they wrote.
- Only the dashboard can add people, never a chat.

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

`mvn verify` runs all the tests with a pretend Claude, so it costs nothing. All settings are explained in `.env.example`.

| Folder | What is in it |
|---|---|
| `src/main/java/gm/anditu` | The app, one small file per job |
| `src/main/resources/static` | The dashboard |
| `scripts` | Install, setup and voice |
| `brain` | How it talks and what it knows about you |

</details>
