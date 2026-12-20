# Anditu

A personal AI agent that lives on your VPS, powered by Claude Code. Talk to it on **WhatsApp** or **Telegram**;
it does the work itself (install things, edit files, run commands, search the web), remembers everything across
both channels, and can answer your contacts on your behalf. Written in Java 21 and Spring Boot, shipped as one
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
- **Crash-safe.** A message is saved to the queue before work starts and replayed after a restart.

## Run it

```bash
cp .env.example .env            # fill in the owner ids, Telegram token, webhook secret, GOWA password
docker compose up -d            # WhatsApp bridge
bash scripts/pair.sh 2207xxxxxxx   # prints a pairing code, no QR
java -jar anditu.jar            # or: mvn spring-boot:run
```

Get `anditu.jar` from the latest GitHub Actions run (artifact `anditu-jar`), copy it to `/opt/anditu` on the VPS
(needs Java 21) and use `deploy/anditu.service`. Works on x86 and ARM alike.

## Test

`mvn verify` runs unit tests, scenario tests (scheduling, channel routing, crash recovery, search) and an app
test against a fake `claude`.

## Layout

One small file per job under `src/main/java/gm/anditu`: `Agent` (pipeline), `Claude`/`Live` (sessions),
`Memory`/`Queue`/`Tasks` (SQLite), `Rules`/`Guard`/`Approvals` (safety), `Telegram*`/`Whatsapp*` (channels),
`Api` (local endpoints the agent uses), `Scheduler`/`When` (time triggers).
