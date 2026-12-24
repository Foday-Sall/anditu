# Anditu

A personal AI agent that lives on your VPS, powered by Claude Code. Talk to it on **WhatsApp** or **Telegram**;
it does the work itself (install things, edit files, run commands, search the web), remembers everything across
both channels, reads your photos, files and voice notes, sends files back, and can answer your contacts on your behalf. Written in Java 21 and Spring Boot, shipped as one
jar.

*Anditu* is from Fula, the stem of the verb "to remember".

## How it works

```
WhatsApp (GOWA) --webhook--\                          /-- claude -p (owner: one shared session, all tools)
                            >-- durable queue --> Agent
Telegram (long poll) ------/        |                 \-- claude -p (each guest: no tools)
                                    +-- SQLite: messages + FTS5 search, facts, tasks
```

- **One memory, many channels.** Every message from every channel goes into one SQLite table tagged with its
  channel and time. The owner talks to one Claude session, so what you said on WhatsApp is known on Telegram.
- **Answers go where you asked.** A scheduled task remembers the channel it was created on (or the one you name:
  `@telegram`, `@whatsapp`), so "reply in 5 minutes" on WhatsApp lands on WhatsApp even if you moved to Telegram.
- **Safety in code, not in the prompt.** Every Bash command and file edit asks you "yes or no" on your phone first
  and fails closed; some commands are denied outright (`Rules.java`); secrets and your numbers are stripped from
  every outgoing message (`Guard.java`); contacts get a Claude with no tools at all.
- **Files and apps.** Ask for a file and it is sent to you; say "reply on Telegram" from WhatsApp and it does.
- **The allow list lives on the dashboard only.** Add a WhatsApp number there and it can talk to a no-tools Claude that
  follows your instructions for that person. It cannot be changed from a chat. Anyone else gets no answer; you are told
  that they wrote.
- **You stay in control.** You see and approve each message you ask it to send (once, when you schedule it for later).
  Send `stop` to halt all of it, `start` to resume.
- **Replies feel natural.** Contacts see "typing..." and get short, texting-style answers.
- **Crash-safe.** A message is saved to the queue before work starts and replayed after a restart, in order.
- **Your tools from chat.** The agent can search everything said on both channels, save facts, list and cancel
  scheduled tasks, say who was talked to, and message a number now or later (`fri 09:00`, `2026-12-31 09:00`).
  It hears what contacts wrote since your last message. Send `/new` to start a fresh session; messages and facts stay.
- **Light on a small VPS.** At most `ANDITU_MAX_LIVE` claude processes stay warm (default 3, about 200 MB each).

## Run it

```bash
bash scripts/setup.sh           # writes .env; owner ids and the bot token can be set on the dashboard
docker compose up -d            # WhatsApp bridge
bash scripts/pair.sh 2207xxxxxxx   # prints a pairing code, no QR (a spare SIM lets you chat on WhatsApp too)
java -jar anditu.jar            # or: mvn spring-boot:run
```

On the VPS (needs JDK 21 and Maven): `mvn -DskipTests package`, then `java -jar target/anditu.jar`.
For a service, copy the jar to `/opt/anditu/anditu.jar` and use `deploy/anditu.service`.

Voice notes are transcribed on the VPS by `scripts/transcribe.py` (`pip install faster-whisper`, set
`ANDITU_TRANSCRIBE`). Photos and files are kept for 7 days in `data/work/media`.

## Admins

Give Anditu its own WhatsApp number. On the dashboard add up to two trusted admins per app: type a WhatsApp number, or for
Telegram paste the bot token and press "Make me admin". Admins get the full agent on your server (commands still ask them
for a yes). They share one memory.

## Dashboard

One page to pair WhatsApp and Telegram, choose who may text it, say if they are male or female, give instructions per person and edit the prompt.
It only answers on the server itself, so reach it through an SSH tunnel from your computer:

```bash
ssh -L 8088:127.0.0.1:8088 ubuntu@YOUR_SERVER   # then open http://localhost:8088
```

First install: `bash scripts/setup.sh` writes `.env` with fresh passwords and prints the dashboard one.
Do not open port 8088 to the internet. If the server uses ufw, let only Docker reach it, or WhatsApp messages never arrive:
`sudo ufw allow from 172.16.0.0/12 to any port 8088 proto tcp`

## Test

`mvn verify` runs unit tests and app tests against a fake `claude`: scheduling, channel routing, turn order, crash
recovery, search, the owner's tools and the process cap.

## Layout

One small file per job under `src/main/java/gm/anditu`: `Agent` (pipeline), `Claude`/`Live` (sessions),
`Memory`/`Queue`/`Tasks` (SQLite), `Rules`/`Guard`/`Approvals` (safety), `Telegram*`/`Whatsapp*` (channels),
`Api` (local endpoints the agent uses), `Scheduler`/`When` (time triggers).
