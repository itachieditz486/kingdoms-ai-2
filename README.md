# Kingdoms AI Bridge

Fabric add-on for **Unstable Kingdoms 1.0.53** (Minecraft 1.21.11, Java 21) that gives its NPCs/bots individual
personalities, persistent memories, witness-based awareness, ambient conversation, equipment, diplomacy and real squad missions.
It contains **no** Unstable Kingdoms or VexBot code/assets; it talks to both through guarded reflection.

> **Status: v0.5.0. Compiles and passes 521 checks against test stand-ins, but has NOT yet had a real Gradle build and has NOT been run in Minecraft.**
> Read `docs/STATUS.md` before relying on anything.

## Build it with GitHub only (no Java, Gradle, PowerShell or CMD on your PC)
1. On github.com click **New repository**, name it (e.g. `Kingdoms-AI-Bridge`), keep it empty, **Create repository**.
2. Unzip the project ZIP. On the new repo page click **uploading an existing file** and drag in **everything inside the unzipped folder**
   (including the hidden-looking `.github` folder), then **Commit changes**. (GitHub allows up to 100 files per upload; this project has 54.)
   *If the `.github` folder did not upload:* click **Add file -> Create new file**, type `.github/workflows/build.yml` as the name, paste the contents of that file from the ZIP, commit.
3. Open the **Actions** tab. The workflow **Build Kingdoms AI Bridge** starts by itself (or click it -> **Run workflow**).
4. Wait for the run to finish (roughly 5-10 minutes the first time). Green check = built.
5. Open the run, scroll to **Artifacts**, download **Kingdoms-AI-Bridge-jar**, unzip it, and put the `.jar` in your `mods` folder.
6. If the run is **red**: open it, and copy the **"Build failed - key lines"** box from the run summary (or download the **build-logs-and-reports** artifact) and send it back. Nothing needs to be edited by hand.

The workflow takes Loom/Gradle/Yarn/Loader/Fabric API versions from Fabric's official example mod for 1.21.11 and checks each against
the official metadata, so you never need to pick versions. The exact set used is saved as the artifact **resolved-build-config**.

## Install (after CI produces the JAR)
1. Use Minecraft 1.21.11 with Fabric Loader >= 0.19.3 and a Fabric API build for 1.21.11.
2. Put in `mods/`: `kingdoms-ai-bridge-0.3.0.jar`, **Unstable Kingdoms 1.0.53**, **VexBot >= 3.1.15** (+ its kits).
3. Start once; edit `config/kingdoms_ai_bridge.json`. Set the key via env var `OPENROUTER_API_KEY` (preferred) or `apiKey`.
4. Without a key everything still works offline with rule-based English/Arabic orders; only free-form chat and ambient chat need the API.

## Configure the AI (no file editing)
Minecraft -> **Mods** -> **Kingdoms AI Bridge** -> **Config** (needs Mod Menu): paste your OpenRouter API key (masked; **Show** reveals it), check the
endpoint and model, click **Test API connection**, then **Save**. It applies immediately and is stored in `config/kingdoms_ai_bridge.json`.
On a dedicated server without Mod Menu, set the `OPENROUTER_API_KEY` environment variable or edit that file once.

**Which key wins:** if the environment variable `OPENROUTER_API_KEY` is set, it **overrides** the key stored in the file and shown in the screen
(the screen says so). The environment key is never written to the file and never logged. With no variable set, the key in
`config/kingdoms_ai_bridge.json` is used. Saving keeps every other setting in that file.

## Trust
`/kai everyone trust me` shows whether the switch is ON or OFF (it never changes anything by itself); `/kai everyone trust me on` / `off` switches it.
ON = every NPC, including ones that spawn later, stops refusing your orders/recruitment for lack of trust (courage still applies). OFF = each NPC's own trust.
Without the switch, trust grows from orders NPCs carry out, finished squad missions and recruitment, and old distrust slowly heals. `/kai npc <name>` shows the value.
This is the add-on's own trust. It does not change Unstable Kingdoms' own rules (for example what a guard asks as payment); see `docs/STATUS.md`.

## Talking to NPCs
`Yassine, follow me` / `Yassine: hello` / `Yassine hello` / `Hey Yassine, how are you?`, multi-word names work (`Ann Marie, stop`),
and groups: `my army, ...`, `my team, ...`, `all of you here, ...`, `everyone, ...`, `all, ...` (only YOUR group's loaded members; "all of you here" = within 32 blocks).
`/kai say <same text>` goes through the exact same code as typed chat. If it works but typing does not, **Chat commands** is probably OFF (the log says so once at startup/first chat).
NPC does not answer? Turn **Debug mode** on in the config screen and watch the log for `[chat] [address] [local] [ai] [reply]`, and run `/kai roster`.

## Using it
- Address an NPC, a squad or everyone in normal chat: `Yassine, follow me`, `Alpha, go to <place>`, `Everyone, return to base`,
  `Yassine, attack <name>`, `This is our base` (after addressing someone), Arabic: `<name>، اتبعني`, `الجميع ارجعوا`.
- `/kai recruit <npc>` · `/kai base set` · `/kai squad create <name> [commander]` · `/kai squad add <squad> <npc>` ·
  `/kai squad send <squad> <place>` · `/kai squad return|cancel <squad>` · `/kai status` · `/kai npc <name>` · `/kai say <text>` ·
  `/kai debug place <name>` (shows whether Unstable Kingdoms place coordinates could be read).
- Equipment: `Yassine, equip as archer` / `arm yourselves` / `/kai kit give <npc> <role|kit>`.
- Diplomacy: `Yassine, ally with Boris` / `make peace with Boris` / `/kai diplomacy status|propose|break`.
- Verify against your real Unstable Kingdoms JAR (no game needed): add `--behavior` to also get `uk-behavior-report.md`.
- (old note) `python3 scripts/inspect-uk.py path/to/UnstableKingdoms-1.0.53.jar` → `uk-inspect-report.md`.
- Diagnostics: `/kai roster`, `/kai uk probe` (how each original-mod call bound), `/kai uk inspect <Class>` (real signatures of e.g. Wars, RoyalArmy, Hiring).
- Idle group members wander near their base by day and rest at night (config `wanderEnabled`, `autonomyScope`).

## Tests
`sh test-harness/run.sh` compiles the sources against stand-ins and runs the checks. CI runs it before the build as an informational
step (a failure there is reported but never blocks the JAR).

## Build details (optional reading)
- `scripts/resolve-versions.py` (first CI step): reads the official FabricMC example mod for the project's Minecraft version, extracts
  Loom, Gradle, Yarn mappings, Loader and Fabric API, verifies each against the official metadata (`scripts/verify-deps.py`), and uses
  them for that run only. If the template is unreachable it verifies the pins in `gradle.properties` instead. It never guesses.
- The mod's own minimum Fabric Loader (`loader_min_version`, 0.19.3) is independent of the Loader used to build.
- Gradle runs from `gradle/actions/setup-gradle` at the resolved version (no wrapper is required). The JAR is taken from `build/libs`
  and checked: real `fabric.mod.json`, main class present, classes remapped to intermediary names.
