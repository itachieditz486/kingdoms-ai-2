# Status report — v0.5.0

## Read this first: what "compiled" and "tested" mean here
There is still **no green Gradle build and no Minecraft run**. What exists is:

* **Compiled against stand-ins** — every source file (including the entrypoint and `/kai` commands) compiles with
  javac 21 against hand-written stand-ins for Minecraft / Fabric / Brigadier / Gson / SLF4J (`test-harness/stubs`).
  The stand-ins encode *my assumption* of those APIs; they prove internal consistency, **not** that the real
  1.21.11 Yarn names exist. The real compile happens in GitHub Actions (Gradle) and has **not run yet**.
* **Tested against stand-ins/fakes** — 521 automated checks (`test-harness/run.sh`, also run in CI) exercise the logic
  with a mini JSON library, a fake world, and fake VexBot / Unstable Kingdoms classes whose signatures mirror the
  verified VexBot ones and the signatures in your notes. They prove the plumbing and logic, **not** the real mods' behaviour.
* **Tested in Minecraft: nothing.**

Real verification achieved: every VexBot binding the add-on uses (`VexBotApi`, `VexBotEvents`, `KitManager`) was checked
against the **actual descriptors in the supplied VexBot 3.1.15 JAR** and matches exactly (parameter and return types).

## v0.5.0: trust system, "everyone trust me", and what is NOT done
Scope of the word "trust": this is the add-on's OWN trust model (`social/Trust.java`, NPC -> player, -100..100, stored in the add-on's JSON). It does **not** read or
write Unstable Kingdoms' internal friendship/trust data (`Npcs$Npc.friend`), because no UK method body has been inspected (the UK JAR is not available to the author).

| Item | Implemented | Tested (stand-ins/fakes) | In game |
|---|---|---|---|
| `/kai everyone trust me` (status only, never changes state), `... on`, `... off`; repeated ON/OFF is reported; per player; server switch `allowGlobalTrust` | yes | yes | **not yet** |
| ON: trust-based refusals of orders and recruitment disappear for all NPCs, including NPCs that spawn later (evaluated at decision time, nothing pre-written); OFF restores each NPC's own values untouched. Courage and character still apply (a coward still refuses a suicidal fight) | yes | yes | **not yet** |
| Normal progression: per-NPC baseline from character (kind/honest up, greedy down), gradual gain from accepted orders (+3 scaled 0.6-1.4x by kindness/honesty, 60 s cooldown per NPC) and finished squad missions (+5), recruitment (+5); bad history heals +1 per 10 quiet minutes up to 0 (never permanent); refusal only below -30 and it states the real value; persisted across restarts | yes | yes | **not yet** |
| Gifts and "helping NPCs" as trust sources | **no** | - | - | needs the real Unstable Kingdoms item/gift mechanics |
| **Guard emerald payments** | **NOT implemented** | - | - | see below |
| `/kai npc <name>` shows "Trust in you" | yes | yes | not yet |

### Guard emerald payments: blocked on evidence, nothing was invented
How Unstable Kingdoms takes emeralds (inventory check on a button/book action, a dropped item entity, a chat answer to `Guards.answer`, `Hiring.hire`, ...) cannot be
known from the signature list alone; no method body has been read. Writing a payment path now would mean guessing, which could consume emeralds twice or claim a
payment that never happened. What exists instead is the tool that finds the answer in YOUR jar:

`py scripts\inspect-uk.py "<path>\UnstableKingdoms-1.0.53.jar" --find emerald,pay,paid,afford,trust,guard --behavior`

It writes `uk-find-report.md` (every method whose text/name/fields mention those words, with the messages it can print, what it calls and which fields it touches) and
`uk-behavior-report.md`. The NPC's "where are the emeralds?" line will be in there with the method that checks for them. Send both files and the payment interaction can be
implemented against the real code (and its single-consumption guarantee tested).

### Must still be tested inside Minecraft
1. `/kai everyone trust me on/off/(status)` output and effect on an NPC that refuses; an NPC spawned after ON.
2. That trust rises with orders over a few minutes and a distrustful NPC eventually cooperates (`/kai npc <name>` shows the value).
3. That the Unstable Kingdoms guard payment problem is unchanged by this version (it is not addressed).
4. Everything listed as "not yet verified in game" in the earlier sections.

## v0.4.2: normal chat vs `/kai say` (small change)
Inspection result: normal chat already had an entry point (`ServerMessageEvents.CHAT_MESSAGE` in `KingdomsAiBridge.java`) that calls the same `Orders.handleChat` as
`/kai say`. Adding a second hook would have delivered every order twice, so none was added. The only difference between the two doors is that chat is gated by
the `chatCommands` setting. New in this version: when that setting is OFF, a single WARN line (once per session, no message text) says typed chat is not being
checked and that `/kai say` still works. Tests (stand-ins only) assert: exactly one chat handler; each order via chat and via `/kai say` arrives once; ordinary chat
produces no reply and no order; with chatCommands OFF chat is ignored, `/kai say` is unchanged, and the warning appears exactly once. **Not verified in game:**
that the Fabric chat event fires for typed messages on your setup. If `/kai say` works and typing does not, check Chat commands in the config screen, then turn
Debug on: no `[chat]` line at all means the event did not reach the mod.

## v0.4.1: the 0.4.0 config-screen failure, and what is now enforced
**Finding (confirmed by the user from the real 0.4.0 JAR):** `ConfigEditor` was present but there was no `modmenu` entrypoint and no screen classes.
**Cause (design flaw, mine):** in 0.4.0 the screen was compiled only if CI resolved a Mod Menu version; when that lookup failed (or the screen
failed to compile) the build silently dropped the screen and still published a green JAR. I cannot see your run's log, so I do not know which of
the two happened. **Both paths are now closed:**
1. The screen is always compiled. The Mod Menu API comes from (a) the real artifact (Modrinth-matched version, else newest release on the official
   TerraformersMC maven; development dependency only) or (b) a hand-written API stand-in in `src/modmenuStub` that is **excluded from the JAR**.
2. `fabric.mod.json` always registers the `modmenu` entrypoint `dev.kingdomsai.bridge.client.KaiModMenu` (plus `suggests: modmenu`).
3. The workflow inspects the BUILT JAR: `KaiConfigScreen.class`, `KaiModMenu.class`, `ConfigEditor.class`, the `modmenu` entry in `fabric.mod.json`,
   that `KaiModMenu` references `com/terraformersmc/modmenu/api/ModMenuApi`, that no Mod Menu stand-in leaked, and that classes are remapped.
   If the screen is missing the run is marked **FAILED (red)**, the JAR is uploaded only as `Kingdoms-AI-Bridge-jar-WITHOUT-config-screen`, and the
   first compile errors are printed in the run summary. Only a JAR that passes is uploaded as `Kingdoms-AI-Bridge-jar`. (These checks were dry-run on
   synthetic JARs, positive and negative cases; never on a real build.)

| Item | Compiled | Tested (stand-ins/fakes) | In a real JAR | In game |
|---|---|---|---|---|
| Screen: masked key + Show/Hide, endpoint, model, Test connection, Save, Cancel (becomes Close after saving), chat toggle, debug toggle, env-override note | against stand-ins only | yes (all buttons/fields, Cancel discards, Save merges) | **not yet seen** | **no** |
| `ModMenuApi` implementation + `modmenu` entrypoint | against the stand-in only | yes | **not yet seen** | **no** |
| `OPENROUTER_API_KEY` precedence: the environment key OVERRIDES the key in `config/kingdoms_ai_bridge.json` and the screen; the file's own key stays in the file and is shown in the screen; the env key is never written to disk or logged; the screen shows a notice when it is active | yes | yes (separate JVM run with the variable set) | not yet | no |
| `All of you here, defend me` / `Aria, protect me`: "defend me" = stay with the player (via `Bots.follow`, task "defending <player>"); whether Unstable Kingdoms companions then fight is the original mod's behaviour, **unverified** | yes | yes | not yet | **no** |
| Addressing formats `Yassine, hello` / `Yassine: hello` / `Yassine hello` / `My army, follow me` / `All of you here, defend me`; full path chat event -> address -> Orders -> local rule or OpenRouter -> chat verified end to end against a local HTTP server and fakes | yes | yes | not yet | **no** |

**What still cannot be claimed:** that the screen appears under Esc -> Mods -> Kingdoms AI Bridge -> Config in the game, that the Minecraft client
names in `KaiConfigScreen` match 1.21.11 (a mismatch will now fail the run loudly and name the error), or that NPC conversations work in game.
No JAR from this version exists yet; it is produced by your GitHub Actions run.

## v0.4.0: what changed (superseded by the v0.4.1 findings above)
Reported by the user: v0.3.1 was built by their own GitHub Actions run and inspected. **v0.4.0 has not been built by anyone yet.**

| Change | Compiled | Tested (stand-ins/fakes) | Verified in game |
|---|---|---|---|
| Addressing rewritten: longest live NPC/squad name first, multi-word names, `,` `:` `;` or plain space, greeting prefix, "ordinary chat" protection (space-only needs an order verb or speech opener) | yes (stand-ins) | yes | **no** |
| Group phrases: `my army`, `my team`, `all of you here`, `everyone`, `all` (+ Arabic). Resolve ONLY to the player's own group members that are loaded; `my army`/`my team` = all of them, `all of you here` = within 32 blocks (`hereRange`), `everyone`/`all` = within 64 (`commandRange`). Weak words need a real order | yes | yes | **no** |
| Chat path traced and instrumented: stages `[event] [chat] [address] [local] [ai] [reply]` in the log when Debug is on; every addressed message gets an answer; clear "AI is not configured" message with where to set it; real HTTP/network error in the log (redacted) and a short reason in chat for 401/402/404/429/5xx/timeout/network/malformed | yes | yes | **no** |
| `/kai roster` now starts with the LIVE roster and how many VexBot bots Unstable Kingdoms does not claim (`Bots.isOurs`), the most likely hidden reason an NPC "does not answer" | yes | yes | **no** |
| Mod Menu config screen (Mods > Kingdoms AI Bridge > Config): masked API key + show/hide, endpoint, model, Test API connection, Save, chat commands on/off, debug on/off. Saves into the existing `config/kingdoms_ai_bridge.json` by MERGING (all other and unknown fields kept, `.bak` made, corrupt files never overwritten), applies immediately, key never logged | **only against hand-written stand-ins for Screen/widgets/Mod Menu**; real compile happens in CI | editor + screen behaviour yes | **no** |
| Mod Menu dependency: version resolved in CI from Modrinth (supports this Minecraft version) and verified on the TerraformersMC maven; `modCompileOnly`, optional at runtime (`suggests`). If it cannot be resolved, or the screen fails to compile, the workflow builds WITHOUT the screen and says so in the run summary | n/a | resolver logic unit-tested on synthetic data | **no** |

**Honest limits of this version:** the screen's Minecraft client API names (`Screen`, `TextFieldWidget`, `ButtonWidget.builder`, `DrawContext`, `setRenderTextProvider`, `OrderedText.styledForwardsVisitedString`, ...) are unverified against 1.21.11 Yarn; the Mod Menu version is not yet known; whether the real Mod Menu shows a config button for this mod is unproven. A passing build does NOT mean the chat system works in game.

## v0.3.0: state of every blocker
**A real Fabric JAR has NOT been built. The project is NOT complete.**

| Blocker | State |
|---|---|
| Real Gradle build | **Not run.** The authoring environment cannot run GitHub Actions (no network/Gradle/Minecraft artifacts). v0.3.1 makes GitHub Actions the only build path: `build.yml` (push / pull_request / workflow_dispatch, ubuntu-latest, Temurin 21, `setup-gradle@v4`) resolves versions from Fabric's official example mod and verifies them, runs the logic tests informationally, runs `gradle build`, verifies the JAR (real remapped Fabric mod), uploads it, and always uploads logs/reports plus the exact build config. **The workflow has never run.** `resolve-versions.py`'s parsing is unit-tested on synthetic template text only; whether the real template's layout matches is unproven until the first run. |
| Unstable Kingdoms signatures | **Verified against the real 1.0.53 JAR** (your local report, saved in `docs/uk-inspect-report-1.0.53.md`): all 10 bindings match, including types and return values: `Bots.isOurs/follow/attack`, `VexBotBridge.walkTo/walking/stopWalking/bot`, `Places.byName/nearestName`, `RoyalArmy.ours`. |
| Unstable Kingdoms **behaviour** | **Not verified.** A signature does not prove what a method does, and no method body has been inspected yet (only the descriptor list exists). `scripts/inspect-uk.py --behavior` now writes `uk-behavior-report.md`: for `Hiring`, `Memory`, `RoyalArmy`, `Wars`, `Npcs`, `Bots`, `VexBotBridge` methods it lists the calls, field accesses, string literals, allocations and branching found in the bytecode. The scanner was tested on real VexBot bytecode. Send that report and the integrations below can be written against evidence. |
| VexBot bindings | **Verified against the real JAR** (10/10). New finding from its bytecode: `KitManager.give` = `load` + `apply` + `loadEnder` + `applyEnder`, and `apply` calls `Inventory.clear()` before setting slots, so **equipping an NPC replaces its whole inventory** (ender chest slots are overwritten too). |
| Fabric API events | **Verified against real 1.21.11 bytecode** (VexBot): lifecycle, tick, `CommandRegistrationCallback`, `ServerLivingEntityEvents.ALLOW_DAMAGE`, `FabricLoader#getConfigDir`. **Not evidenced:** `ServerMessageEvents.CHAT_MESSAGE` (normal-chat orders). |
| Yarn names | Not verifiable offline. Risk reduced in v0.2.1 (`MinecraftServer#getWorlds` for dimensions; world time resolved at runtime). Remaining compile-time Minecraft names are long-standing but unchecked until Gradle runs. |
| Dependency pins | Unverified guesses; `verify-deps.py` (CI and local script) checks them against official metadata. |

## Build foundation (unchanged, still unverified)
| Item | State |
|---|---|
| Pins in `gradle.properties` (Gradle 8.14.3, Loom 1.13.6, Yarn 1.21.11+build.3, Loader 0.19.3, Fabric API 0.139.5+1.21.11) | **Guesses.** CI step `scripts/verify-deps.py` fails with real candidates if any does not exist upstream. Tool-to-tool compatibility is proven only by a green build. |
| Gradle wrapper | properties written; jar/scripts generated by CI and uploaded as an artifact to commit once |
| `.github/workflows/build.yml` | Java 21; verify-deps → wrapper → **logic tests** → build → uploads `Kingdoms-AI-Bridge-jar`, `test-report`, `gradle-wrapper-files`. **Has not run.** |

## Requested items
| # | Item | Implemented | Compiled (stand-ins) | Tested (stand-ins/fakes) | Notes / limits |
|---|---|---|---|---|---|
| 1 | VexBot kits for equipment | yes: role→kit by classifying real kit contents; exact kit names; pool filter; `/kai kit`, chat "equip as archer / arm yourself"; kit re-applied after respawn | yes | yes | Real kit names are player names, so roles are inferred from items. Relies on `ItemStack#toString` containing item ids (both `minecraft:bow` and `bow` forms handled; unreadable kits are skipped, never guessed). `KitManager.give` **replaces the whole inventory** (verified from bytecode: `Inventory.clear()` then set slots). Only applied on explicit orders, never to NPCs outside a player's group. |
| 2 | Autonomy, wandering, schedules | yes: day / dusk / night phases, personality-scaled roaming around home (group base or first-seen spot), sleep-at-home, never overrides orders, missions, follow/defend | yes | logic yes, wiring yes | Default scope **group only** so it cannot fight Unstable Kingdoms' own `Wanderers`/`Crowds` (config `autonomyScope: all` available). Movement goes through the unverified `VexBotBridge.walkTo`. Time-of-day uses `ServerWorld#getTimeOfDay` (mapping unverified; falls back to tick count). |
| 3 | Alliances, rivalries, diplomacy, negotiation | yes: proposal → accept / counter-offer / reject-with-reason; rivalry only between NPCs that actually dislike each other; autonomous after ambient chats; alliance decay; player-ordered via chat and `/kai diplomacy` | yes | yes | Add-on layer only (`AI_PERSONAL`); does **not** change Unstable Kingdoms' faction relations. Real effects: allies refuse to be ordered against each other, allies hear gossip at double range, relationships/memories update. |
| 4 | Wars / RoyalArmy / Hiring / Npcs / Memory | **partial** | yes | yes (fake) | Signatures are now **real** (see blockers) but behaviour is uninspected. Implemented: NPCs the original `RoyalArmy.ours(String):boolean` reports as army members are not commandable through this add-on (only if that exact signature binds); `/kai uk probe` and `/kai uk inspect <Class>` print the real signatures on your install. Also read-only `/kai army`: prints `RoyalArmy.ORDERS`, `CATS` and recruiter count (public static constants, no mod code invoked). **No calls into `Wars`, `Hiring`, `Npcs`, `Memory`, `RoyalArmy.action` or any army/war/hiring action** until their bytecode behaviour is reviewed — e.g. `Hiring.hire(player,String)` or `Memory.note(server,String,player,String)` have unknown String semantics and side effects. Run `scripts/inspect-uk.py` on your Unstable Kingdoms JAR (or `/kai uk inspect <Class>` in game) and send the output; then these can be bound properly. |
| 5 | Discovery, identity, reconnection | yes: periodic roster, online/away tracking, new-UUID respawns re-attach to the old identity (memories, group, squads, relations, agreements follow), reconnect event persisted | yes | yes | Limit: if Unstable Kingdoms reuses a name for a *different* NPC, it inherits that profile. |
| 6 | Compatibility / verified calls | typed reflective lookups with a binding report logged at startup; `scripts/inspect-uk.py`; McCompat hardened (see blockers) | yes | VexBot + Fabric events: **verified against real bytecode**; Unstable Kingdoms: only against your notes until you run the inspect tool | Still unverified: Yarn names in `integration/McCompat.java` (e.g. `Entity#getEntityWorld`), Fabric API event names, all Unstable Kingdoms method semantics (`walkTo` 3rd arg, `follow`/`attack` return values, `Places.byName` return shape). |
| 7 | Normal chat, no slash commands | yes (+ follow-up without repeating the name for 45 s) | yes | yes | The player's line is still shown publicly; the add-on listens, it does not swallow it. |
| 8 | Testing | see list below | | | |
| 9 | Workflow | updated | n/a | **not run** | |

## What the 521 checks cover
Parser (addressing, English/Arabic rules, "go to the bus stop" ≠ stop, AI-output validation, injection/invented intents); personality
determinism and decisions; store (round-trip, 40-memory cap, corruption → backup recovery, newer-schema protection, reconnection
re-keying everywhere); roster; perception (range, identification, confidence, hop-limited gossip, ally double range); diplomacy;
autonomy; kits; reflection bindings (EXACT, no lenient); squad state machine incl. honest FAILED/timeouts and no double-booking;
chat orders (membership, range, Royal Army, attack safety incl. allies/players/commander, equip, diplomacy, squads); OpenRouter
client against a local HTTP server (success, 429, 500, malformed, no key, remote-http refused, rate limit, concurrency cap, provider
offline, key never logged); ambient chat; the real entrypoint wiring (events, ticks, damage/death hooks, reconnect + kit
re-apply, autonomy, shutdown save) and every `/kai` command.

## Bugs the tests found and I fixed (so they are not in your build)
* Neutral NPCs could declare rivalry on each other (needed real dislike).
* An unreadable kit matched the "light" role.
* `profile(name, null)` created duplicate placeholder identities (broke memory persistence).
* Reconnection was applied silently by whichever code path touched the new UUID first, so the roster missed it and the kit was
  not re-applied.
* Bare "stop"/"status" matched inside sentences ("go to the bus stop").
* Lambda-variable clash in ambient chat; `orders::setBase` evaluated before the server existed (NPE at startup).

## Unsupported / not done
* Pending the behaviour report (signatures known, behaviour not): Hiring (`hire`, `page`), RoyalArmy (`action`, `points`, `reserve`, `factionName`), Wars (`callBattle`, `start`, `owner`, `holder`, `nearestContestedFor`), Npcs (`get`, `store`, trait import from `Npcs$Npc`: needs `Npcs$Kind` values from the report), Memory (`note`, `witnessed`: could feed Unstable Kingdoms' own witness system, semantics unknown).
* Real wars, army and hiring actions (signatures unknown), see #4.
* Guard reactions are advisory only; original guards keep authority.
* Teleport / off-screen mission simulation: unloaded squads fail honestly after 60 s.
* Line-of-sight raycasts for witnesses (distance only).
* Importing Unstable Kingdoms' own NPC trait fields (`Npcs.Kind` values unknown); personalities are generated by this add-on.

## Biggest risks for the first real build
1. `ServerMessageEvents.CHAT_MESSAGE` and the few remaining Minecraft names in `McCompat.java`/commands (compile errors will concentrate there).
2. First-run behaviour of the reflective calls: read the `[binding]` lines in the log and `/kai uk probe`.
3. Pins in `gradle.properties`.
