# Release checklist

Getting this build onto AMP. Roughly 45 minutes for this release -- the world
backups and the boot test in step 0 are the bulk of it.

**Four things go up:** two jars and two asset packs. No AMP configuration --
addresses are baked into the jars you build (step 4 explains how).

## 0. Before anything — this release only

### Two gates that are not yet met

> ⚠ **This build has never been booted.** The 0.8.3 port compiles, but no server
> has run it. The scheduler was rewritten — every timed thing in the game
> (power-up spawns, speed-boost expiry, vote countdown, HUD re-apply) now goes
> through `TaskRegistry` instead of the executor Update 8 deleted. A compile
> proves none of that actually fires. Run `StartServer.bat` and play a round
> before any of this touches AMP.

> ⚠ **The world backups below have still never been taken.** They were open
> through the Update 7 release too. Everything after this point assumes they
> exist.

- [ ] `StartServer.bat` run, a full round played, no `Failed to validate asset!`
- [ ] Power-ups spawn, speed boost expires, the vote countdown ticks
- [ ] Reload still works on Ability 1

### Server version

Both instances must be on **Hytale 0.8.3** (Update 8) before the plugins go
anywhere near them. Every manifest declares `ServerVersion: ^0.8.3` and the code
is compiled against the 0.8.3 API; on anything older the plugin either refuses to
load or dies on a missing method.

**Update both instances together.** Update 8 changed the client/server protocol
again: a 0.8.x server will not accept Update 7 clients, and the reverse. Players
need the client update before they can connect to either instance, so a staggered
rollout just means a window where nobody can play.

### Back up — assume one step here is irreversible

> ⚠ **Update 7 migrated saved worlds one-way, and it is not known whether Update 8
> does the same.** Treat it as if it does: take the copies *before* the server
> update, not after. Unverified either way — the Update 7 behaviour is the only
> precedent.

- [ ] `universe/` copied down from **both** instances
- [ ] the moshpit instance's `spellshot/` directory copied down — every player's
      level, prestige and stats
- [ ] Both instances updated to 0.8.3
- [ ] Both booted once on 0.8.3 with no plugin changes yet, so a world-migration
      problem is not tangled up with a plugin problem

Also worth knowing before you start:

- **Java 25 or newer is required.** Hytale 0.8.x is compiled for Java 25 — every
  class in the server jar is class file version 69 — and will not start on
  anything older, failing with `UnsupportedClassVersionError` and a class file
  version number rather than anything that names the real problem. AMP's Java
  selection needs to point at 25 or above.

  A newer JVM is fine to *run* on: a JDK 27 runs Java 25 bytecode, and the
  version gate in `StartServer.bat` is a minimum, not an equality. Do not raise
  `jvmToolchain(25)` to match, though — that would emit class files newer than
  the server targets, and any instance still on 25 would refuse to load the
  plugin. Build for 25, run on whatever is installed.

  **Stay on Temurin 25 LTS.** Both instances run it, and AMP's Java dropdown
  offers nothing newer: that list comes from what the container image or host
  actually ships, and AMP's integration lags each release — it was still
  offering only 8/11/17/21 well after 25 was out. Java 27 published on
  15 September 2026, so image coverage is thin.

  There is also nothing to gain. 25 is the LTS; 27 is a six-month release
  superseded in March. Hytale targets 25, and this build compiles for 25, so a
  27 runtime would run the same bytecode with the same behaviour.

  If a future Hytale release *requires* something newer, the move is a per-
  instance AMP configuration change and no rebuild — the lobby and moshpit can
  be done separately, since the Java version has nothing to do with the client
  protocol. Users report that when a version is missing from the dropdown,
  typing the string (`temurin-27-jdk`) into the field and restarting the
  instance can make it selectable, but that is forum folklore rather than
  CubeCoders documentation, and it still needs the JDK present in the image.

  Keep the build on 25 regardless. Gradle 9.2.1 cannot run on JDK 27 (support
  arrived in Gradle 9.8.0) and the Kotlin 2.3.0 Gradle plugin does not support
  it either — a build on 27 silently falls back to a JVM 26 target. Kotlin
  2.5.0-Beta1 is the first with Java 27 support. None of that matters while the
  toolchain stays at 25, which the foojay resolver in settings.gradle.kts will
  fetch on its own.
- A `MaxViewRadius` above 32 is clamped to 32 since Update 7.

---

## 1. Build

```powershell
cd path\to\Spellshot
.\gradlew :moshpit:shadowJar :lobby:shadowJar
```

- [ ] `moshpit\build\libs\moshpit-plugin.jar` — timestamp is from this build
- [ ] `lobby\build\libs\lobby-plugin.jar` — same

Both are needed: this release changes `:core`, which is shaded into each.

---

## 2. Stop the moshpit instance ⚠

**Before uploading anything.** A running server saves its world on shutdown and
will overwrite the marker file you are about to upload. That is exactly how the
previous Nuketown markers were lost.

Use AMP's **Stop**, not a kill — the world flushes on a clean shutdown.

- [ ] Moshpit instance stopped

---

## 3. Upload

> ⚠ **Both asset packs go up again.** The rename to `Spellshot.*` already happened
> last release, so there is nothing to delete this time — but the moshpit pack has
> changed heavily: 54 new sound samples, 18 rewritten sound events, 9 new particle
> files, a new Remington model, the laser knife and its icons. The jar references
> the new sound events by name, so a jar-only upload leaves every gun silent.

### Moshpit instance

| From | To |
|---|---|
| `moshpit\build\libs\moshpit-plugin.jar` | `mods/moshpit-plugin.jar` |
| `moshpit\server\mods\Spellshot.Game\` | `mods/Spellshot.Game/` |

Then **delete `mods/Everlands.Game`**.

The pack must go up this time. It carries the nine ADS interactions, the rewired
firearm items, the grenade cook step, the M40's reticle fix and the whole loadout
menu — the jar references all of them and none of it exists in the old pack.

**Markers only if they are missing up there.** Do not copy
`MiniGameArenaResource.json` into `universe/` on a running server — see below.

### Lobby instance

| From | To |
|---|---|
| `lobby\build\libs\lobby-plugin.jar` | `mods/lobby-plugin.jar` |
| `lobby\server\mods\Spellshot.Lobby\` | `mods/Spellshot.Lobby/` |

Then **delete `mods/Everlands.Lobby`**.

The lobby jar on AMP predates the 0.7.x port entirely and will not run. Rebuild
it even if nothing in `lobby/` looks changed: `:core` is shaded into it and did
change.

### Do NOT upload

- **World chunk files.** AMP's copy is authoritative; the local `.region.bin`
  files have been modified by local testing. The Nuketown *build* is already on
  AMP — only its markers were missing.
- **`spellshot/` or `everlands/`.** Player progression lives there and AMP's copy
  is the real one. The server renames the directory itself on first boot; creating
  `spellshot/` by hand makes it skip the migration and every player starts at
  level 1 with their real data stranded in the old folder.

---

## 3a. Arena markers — use `/arena import`, not a file copy

Skip this unless `/arena entries` comes back empty.

**Do not copy `MiniGameArenaResource.json` into `universe/` on a live server.** The
server reads that file once, at world load, and holds it in memory until it stops.
Dropping a new copy over it changes nothing — and the next world save writes the
in-memory version straight back over your file. Doing it in the wrong order has
destroyed this marker set twice, silently both times.

Instead:

1. Copy `moshpit\server\universe\worlds\Moshpit\resources\MiniGameArenaResource.json`
   to the repo root as `arena-markers.json`. The build also drops a copy next to the
   jar in `moshpit\build\libs\`.
2. Upload it to `mods/arena-markers.json` — the same directory as the plugin jar, and
   deliberately so: a bad jar upload fails loudly at boot, so it is the one path you
   can confirm works. A misplaced marker file fails silently.
3. In game: `/arena import`

```
Imported 295 markers from mods/arena-markers.json:
 - mirage: 46
 - dust2: 43
 - raid: 54
 - nuketown: 51
 - rust: 54
 - hijacked: 47
```

Spawns work immediately; there is nothing to overwrite and no ordering to get wrong.
It merges rather than replaces, so markers placed by hand since the export survive.

4. **Stop the instance cleanly.** That save writes the markers into the world, and the
   import becomes one-time rather than every boot.

- [ ] `/arena entries` lists six arenas
- [ ] Died once and got teleported
- [ ] Clean stop performed, so it persists

---

## 4. Addresses — nothing to do on AMP

**AMP has no per-instance environment variable setting.** It is an open feature
request ([CubeCoders/AMP#1321](https://github.com/CubeCoders/AMP/issues/1321));
the environment variables AMP documents are for installing AMP itself and for
Docker deployments, not for game instances.

So the addresses live in the working tree instead, and are held out of every
commit with `skip-worktree`:

| File | Local value | Committed value |
|---|---|---|
| `lobby/.../LobbyConfig.kt` | your host + invite | blank |
| `moshpit/.../LobbyReferral.kt` | your host | blank |

```powershell
git ls-files -v | Select-String "^S"     # confirm both are still protected
```

`git status` will not show these as modified, and `git add -A` will not stage
them. Build from this working tree and the jars carry your addresses; the repo
stays clean.

**If you ever need to edit those files for real:**

```powershell
git update-index --no-skip-worktree <path>   # unprotect
# ...make the change, commit it...
git update-index --skip-worktree <path>      # protect again
```

Two things to know about this arrangement: a `git pull` that changes either file
will fail with a confusing message until you unprotect it, and a fresh clone of
your own repo will have blanks and need the values re-entered.

`SPELLSHOT_GAME_HOST`, `SPELLSHOT_LOBBY_HOST` and `SPELLSHOT_DISCORD_INVITE`
still work if you ever run somewhere that can set them — they win over the
compiled value.

---

## 5. Start and verify

### Moshpit console

- [ ] `Loaded pack: Spellshot:Game from Spellshot.Game` — and no second pack line
      for `Everlands.Game`. If both appear, the old folder is still there.
- [ ] `Migrated progression directory ...everlands -> ...spellshot` on the first
      boot only. If instead you see `No saved progression at ...` then the
      migration did not happen and **stop before anyone logs in** — a save will
      write a fresh file over the empty one.
- [ ] `Spellshot: NN beans initialised` — proves the bean scan found the renamed
      package. Zero beans is silent otherwise.
- [ ] `Registered interaction codec 'CookExplosiveInteraction'` and
      `'ThrowExplosiveInteraction'` — without these the grenades do nothing.
- [ ] No `Failed to setup plugin Spellshot:Moshpit`
- [ ] **`Arena marker store registered`** — the one that matters. If you see
      `ARENAS ARE DISABLED` instead, **stop the server immediately**, before it
      saves and overwrites the marker file with an empty one.
- [ ] `/lobby will refer players to <your lobby host>:5523`

### Lobby console

- [ ] `Registered interaction codec 'LeaderboardInteraction'`
- [ ] No `has no host` warning

### In game

- [ ] `/arena entries` lists all six arenas
- [ ] `/arena info nuketown` reports 51 markers
- [ ] Die once — you get teleported to a spawn
- [ ] Disconnect and rejoin — no `Assert not in thread!` in the console
- [ ] Navigator sends you to moshpit; `/lobby` sends you back
- [ ] Tab opens the loadout page, with the player list showing name, team, K/D
      and a **sane ping** — three digits at most. A four-digit ping means the
      microsecond conversion regressed.
- [ ] Clicking a loadout replaces the player list with the edit panel, and the
      Primary/Secondary/Melee/Utility buttons respond. Dead buttons mean the
      event bindings did not ride along with the appended panel.
- [ ] Leaderboard opens and shows data

### New this release

Timed behaviour first — the scheduler was rewritten for Update 8, and a compile
cannot prove any of it fires:

- [ ] Power-ups spawn on their timer
- [ ] A speed boost expires by itself
- [ ] The map vote counts down and resolves
- [ ] The HUD re-applies after a death

Audio — every gun now has its own sound event, and a stereo file in a world slot
is dropped **silently** along with its whole interaction:

- [ ] No `Failed to validate asset!` for any `SFX_Hex_*` in the console
- [ ] All nine guns audible **to another player** (world sound), not just to you:
      M1911, Revolver, M40, AR14, Thompson, FAMP10, Famas, Remington, DoubleBarrel
- [ ] The Famas and Remington specifically — these two are the ones whose world
      event used to point at an event named `_Local`
- [ ] The M40 sounds different from the Revolver — it has its own interaction now

Art:

- [ ] Fired bullets and surface impacts are blue, and vanilla guns elsewhere are
      unaffected
- [ ] The Remington uses the new model and its animations still play (pump, reload)
- [ ] The knife blade renders **see-through**. Unverified in game: it relies on
      alpha 204, which vanilla uses on `Water_Texture.png`. If it comes out solid,
      the fix is that one alpha value — nothing else changes
- [ ] The knife shows correctly in the hotbar and the loadout menu

---

## 6. Optional — `MiniGame.json`

Not needed for anything above. It adds `Player.MovementConfig: "Default"` to the
moshpit gameplay config — the setting whose absence broke sprinting in the lobby.
Moshpit has the same omission but sprint appears to work, so this is either a
no-op or a fix for something subtly wrong that nobody noticed.

| From | To |
|---|---|
| `moshpit\server\mods\Spellshot.Game\Server\GameplayConfigs\MiniGame.json` | same path under `mods/` |

- [ ] Uploaded, restarted, sprint still behaves

---

## Publishing to GitHub *(independent of the deployment)*

```powershell
git push origin main
```

**Already done for this release, and the force is behind you.** The previous
release's commit had been authored under the wrong GitHub account; re-authoring
it changed its hash, so that one push needed `--force-with-lease` (which aborts
if GitHub holds anything your clone has not seen — plain `--force` would destroy
it). That push has happened. The remote is an ancestor of your branch again, so
this fast-forwards and no force is needed.

Force-pushing over a remote you have not checked is how commits get lost; if a
push is ever rejected for any other reason, find out why before reaching for it.

Your host and Discord invite are not in the published source; `skip-worktree`
keeps them local (step 4). Worth confirming before a push that changes them:

```powershell
git ls-files -v | Select-String "^S"                    # both files still protected
git log -p origin/main..HEAD | Select-String "oathosting"   # no hits = clean
```

---

## If something breaks

```powershell
git stash                      # if you have uncommitted work
git checkout HEAD~1 -- .
.\gradlew :moshpit:shadowJar :lobby:shadowJar
```

`git checkout HEAD~1 -- .` will not touch the two address files — they are
`skip-worktree`, so your values survive a rollback.

**If the arena markers are ever wiped again**, the recovery copies are on disk at
`moshpit\server\universe\worlds\Moshpit\resources\` as
`MiniGameArenaResource.json.with-old-nuketown` (the pre-rebuild set) — and the
current 51-marker set is in git.
